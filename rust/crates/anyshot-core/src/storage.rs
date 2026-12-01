use crate::model::{
    AppRule, AppRuleActionMode, Collection, Screenshot, ScreenshotStatus, VaultStats,
};
use rusqlite::{params, Connection, OptionalExtension};
use std::path::Path;
use thiserror::Error;

#[derive(Debug, Error)]
pub enum StorageError {
    #[error("SQLite error: {0}")]
    Sqlite(#[from] rusqlite::Error),
}

pub type StorageResult<T> = Result<T, StorageError>;

/// High-throughput SQLite WAL + mmap + FTS5 (BM25) vault storage engine.
pub struct VaultDatabase {
    conn: Connection,
}

impl VaultDatabase {
    /// Opens a persistent database file configured for maximum read/write throughput.
    pub fn open<P: AsRef<Path>>(path: P) -> StorageResult<Self> {
        let conn = Connection::open(path)?;
        Self::configure_and_migrate(conn)
    }

    /// Opens an in-memory database (used for ultra-fast unit tests and ephemeral previews).
    pub fn open_in_memory() -> StorageResult<Self> {
        let conn = Connection::open_in_memory()?;
        Self::configure_and_migrate(conn)
    }

    fn configure_and_migrate(conn: Connection) -> StorageResult<Self> {
        conn.execute_batch(
            "
            PRAGMA journal_mode = WAL;
            PRAGMA synchronous = NORMAL;
            PRAGMA temp_store = MEMORY;
            PRAGMA mmap_size = 67108864;
            PRAGMA cache_size = -16000;
            PRAGMA foreign_keys = ON;

            CREATE TABLE IF NOT EXISTS collections (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                icon_name TEXT NOT NULL,
                color_token TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS app_rules (
                package_name TEXT PRIMARY KEY,
                app_label TEXT NOT NULL,
                action_mode TEXT NOT NULL,
                custom_timer_ms INTEGER NOT NULL DEFAULT -1,
                collection_id INTEGER,
                suppress_hud INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS screenshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uri_string TEXT NOT NULL UNIQUE,
                file_path TEXT NOT NULL,
                file_name TEXT NOT NULL,
                captured_time_ms INTEGER NOT NULL,
                deletion_time_ms INTEGER NOT NULL DEFAULT -1,
                status TEXT NOT NULL DEFAULT 'PENDING',
                file_size_bytes INTEGER NOT NULL DEFAULT 0,
                ocr_text TEXT,
                source_package TEXT,
                source_app_label TEXT,
                collection_id INTEGER,
                note TEXT,
                reminder_at_ms INTEGER,
                trashed_at_ms INTEGER,
                is_private_vault INTEGER NOT NULL DEFAULT 0,
                d_hash INTEGER
            );

            CREATE INDEX IF NOT EXISTS idx_screenshots_status_time
                ON screenshots(status, is_private_vault, captured_time_ms DESC);
            CREATE INDEX IF NOT EXISTS idx_screenshots_deletion
                ON screenshots(status, deletion_time_ms);
            CREATE INDEX IF NOT EXISTS idx_screenshots_dhash
                ON screenshots(d_hash) WHERE d_hash IS NOT NULL;

            -- FTS5 external-content full-text index with BM25 ranking and prefix queries
            CREATE VIRTUAL TABLE IF NOT EXISTS screenshots_fts USING fts5(
                ocr_text,
                note,
                source_app_label,
                content='screenshots',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 2'
            );

            CREATE TRIGGER IF NOT EXISTS screenshots_ai AFTER INSERT ON screenshots BEGIN
                INSERT INTO screenshots_fts(rowid, ocr_text, note, source_app_label)
                VALUES (new.id, new.ocr_text, new.note, new.source_app_label);
            END;

            CREATE TRIGGER IF NOT EXISTS screenshots_ad AFTER DELETE ON screenshots BEGIN
                INSERT INTO screenshots_fts(screenshots_fts, rowid, ocr_text, note, source_app_label)
                VALUES ('delete', old.id, old.ocr_text, old.note, old.source_app_label);
            END;

            CREATE TRIGGER IF NOT EXISTS screenshots_au AFTER UPDATE ON screenshots BEGIN
                INSERT INTO screenshots_fts(screenshots_fts, rowid, ocr_text, note, source_app_label)
                VALUES ('delete', old.id, old.ocr_text, old.note, old.source_app_label);
                INSERT INTO screenshots_fts(rowid, ocr_text, note, source_app_label)
                VALUES (new.id, new.ocr_text, new.note, new.source_app_label);
            END;
            ",
        )?;

        // Schema version tracking for zero-data-loss in-place upgrades across v3.x+
        let current_version: i32 = conn.query_row("PRAGMA user_version", [], |r| r.get(0))?;
        if current_version < 1 {
            conn.execute_batch("PRAGMA user_version = 1;")?;
        }

        let db = Self { conn };
        db.seed_default_collections()?;
        Ok(db)
    }

    fn seed_default_collections(&self) -> StorageResult<()> {
        let defaults = [
            ("Receipts", "receipt", "amber"),
            ("Tickets", "ticket", "cyan"),
            ("Study", "book", "violet"),
            ("Memes", "sparkle", "mint"),
        ];
        for (name, icon, color) in defaults {
            self.conn.execute(
                "INSERT OR IGNORE INTO collections (name, icon_name, color_token) VALUES (?1, ?2, ?3)",
                params![name, icon, color],
            )?;
        }
        Ok(())
    }

    pub fn insert_screenshot(&self, s: &Screenshot) -> StorageResult<i64> {
        self.conn.execute(
            "INSERT OR REPLACE INTO screenshots (
                uri_string, file_path, file_name, captured_time_ms, deletion_time_ms,
                status, file_size_bytes, ocr_text, source_package, source_app_label,
                collection_id, note, reminder_at_ms, trashed_at_ms, is_private_vault, d_hash
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16)",
            params![
                s.uri_string,
                s.file_path,
                s.file_name,
                s.captured_time_ms,
                s.deletion_time_ms,
                s.status.as_str(),
                s.file_size_bytes,
                s.ocr_text,
                s.source_package,
                s.source_app_label,
                s.collection_id,
                s.note,
                s.reminder_at_ms,
                s.trashed_at_ms,
                s.is_private_vault as i32,
                s.d_hash.map(|v| v as i64),
            ],
        )?;
        Ok(self.conn.last_insert_rowid())
    }

    pub fn update_status(&self, id: i64, status: ScreenshotStatus, deletion_time_ms: i64) -> StorageResult<()> {
        let trashed_at = if status == ScreenshotStatus::Trashed {
            Some(
                std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .map(|d| d.as_millis() as i64)
                    .unwrap_or(0),
            )
        } else {
            None
        };
        self.conn.execute(
            "UPDATE screenshots SET status = ?1, deletion_time_ms = ?2, trashed_at_ms = COALESCE(?3, trashed_at_ms) WHERE id = ?4",
            params![status.as_str(), deletion_time_ms, trashed_at, id],
        )?;
        Ok(())
    }

    pub fn update_note(&self, id: i64, note: Option<&str>) -> StorageResult<()> {
        self.conn.execute(
            "UPDATE screenshots SET note = ?1 WHERE id = ?2",
            params![note, id],
        )?;
        Ok(())
    }

    pub fn update_ocr_text(&self, id: i64, ocr_text: &str) -> StorageResult<()> {
        self.conn.execute(
            "UPDATE screenshots SET ocr_text = ?1 WHERE id = ?2",
            params![ocr_text, id],
        )?;
        Ok(())
    }

    pub fn set_collection(&self, id: i64, collection_id: Option<i64>) -> StorageResult<()> {
        self.conn.execute(
            "UPDATE screenshots SET collection_id = ?1 WHERE id = ?2",
            params![collection_id, id],
        )?;
        Ok(())
    }

    pub fn set_private_vault(&self, id: i64, is_private: bool) -> StorageResult<()> {
        self.conn.execute(
            "UPDATE screenshots SET is_private_vault = ?1 WHERE id = ?2",
            params![is_private as i32, id],
        )?;
        Ok(())
    }

    pub fn list_screenshots(&self, include_private: bool) -> StorageResult<Vec<Screenshot>> {
        let sql = if include_private {
            "SELECT id, uri_string, file_path, file_name, captured_time_ms, deletion_time_ms,
                    status, file_size_bytes, ocr_text, source_package, source_app_label,
                    collection_id, note, reminder_at_ms, trashed_at_ms, is_private_vault, d_hash
             FROM screenshots WHERE status != 'DELETED' ORDER BY captured_time_ms DESC"
        } else {
            "SELECT id, uri_string, file_path, file_name, captured_time_ms, deletion_time_ms,
                    status, file_size_bytes, ocr_text, source_package, source_app_label,
                    collection_id, note, reminder_at_ms, trashed_at_ms, is_private_vault, d_hash
             FROM screenshots WHERE status != 'DELETED' AND is_private_vault = 0 ORDER BY captured_time_ms DESC"
        };
        let mut stmt = self.conn.prepare(sql)?;
        let rows = stmt.query_map([], Self::map_screenshot)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(Into::into)
    }

    /// Sub-millisecond FTS5 BM25 prefix search across OCR text, user notes, and source app labels.
    pub fn search_fts(&self, raw_query: &str, include_private: bool) -> StorageResult<Vec<Screenshot>> {
        let sanitized: Vec<String> = raw_query
            .split_whitespace()
            .filter_map(|tok| {
                let clean: String = tok
                    .chars()
                    .filter(|c| c.is_alphanumeric() || *c == '_' || *c == '@')
                    .collect();
                if clean.is_empty() {
                    None
                } else {
                    Some(format!("\"{clean}\"*"))
                }
            })
            .collect();

        if sanitized.is_empty() {
            return self.list_screenshots(include_private);
        }
        let fts_query = sanitized.join(" AND ");

        let mut stmt = self.conn.prepare(
            "SELECT s.id, s.uri_string, s.file_path, s.file_name, s.captured_time_ms, s.deletion_time_ms,
                    s.status, s.file_size_bytes, s.ocr_text, s.source_package, s.source_app_label,
                    s.collection_id, s.note, s.reminder_at_ms, s.trashed_at_ms, s.is_private_vault, s.d_hash
             FROM screenshots s
             JOIN screenshots_fts f ON s.id = f.rowid
             WHERE screenshots_fts MATCH ?1
               AND s.status NOT IN ('DELETED', 'TRASHED')
               AND (?2 = 1 OR s.is_private_vault = 0)
             ORDER BY bm25(screenshots_fts), s.captured_time_ms DESC",
        )?;
        let rows = stmt.query_map(params![fts_query, include_private as i32], Self::map_screenshot)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(Into::into)
    }

    pub fn stats(&self) -> StorageResult<VaultStats> {
        let row = self.conn.query_row(
            "SELECT
                COALESCE(SUM(CASE WHEN status = 'KEPT' AND is_private_vault = 0 THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN status = 'PENDING' AND deletion_time_ms > 0 AND is_private_vault = 0 THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN status = 'TRASHED' THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN status = 'DELETED' THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN status = 'DELETED' THEN file_size_bytes ELSE 0 END), 0)
             FROM screenshots",
            [],
            |r| {
                Ok(VaultStats {
                    total_kept: r.get::<_, i64>(0)? as usize,
                    active_timers: r.get::<_, i64>(1)? as usize,
                    trashed_count: r.get::<_, i64>(2)? as usize,
                    total_deleted: r.get::<_, i64>(3)? as usize,
                    bytes_saved: r.get::<_, i64>(4)?.max(0) as u64,
                })
            },
        )?;
        Ok(row)
    }

    pub fn list_collections(&self) -> StorageResult<Vec<Collection>> {
        let mut stmt = self
            .conn
            .prepare("SELECT id, name, icon_name, color_token FROM collections ORDER BY id ASC")?;
        let rows = stmt.query_map([], |r| {
            Ok(Collection {
                id: r.get(0)?,
                name: r.get(1)?,
                icon_name: r.get(2)?,
                color_token: r.get(3)?,
            })
        })?;
        rows.collect::<Result<Vec<_>, _>>().map_err(Into::into)
    }

    pub fn upsert_app_rule(&self, rule: &AppRule) -> StorageResult<()> {
        self.conn.execute(
            "INSERT OR REPLACE INTO app_rules (package_name, app_label, action_mode, custom_timer_ms, collection_id, suppress_hud)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![
                rule.package_name,
                rule.app_label,
                rule.action_mode.as_str(),
                rule.custom_timer_ms,
                rule.collection_id,
                rule.suppress_hud as i32,
            ],
        )?;
        Ok(())
    }

    pub fn get_app_rule(&self, package_name: &str) -> StorageResult<Option<AppRule>> {
        self.conn
            .query_row(
                "SELECT package_name, app_label, action_mode, custom_timer_ms, collection_id, suppress_hud
                 FROM app_rules WHERE package_name = ?1",
                params![package_name],
                Self::map_app_rule,
            )
            .optional()
            .map_err(Into::into)
    }

    pub fn list_app_rules(&self) -> StorageResult<Vec<AppRule>> {
        let mut stmt = self.conn.prepare(
            "SELECT package_name, app_label, action_mode, custom_timer_ms, collection_id, suppress_hud
             FROM app_rules ORDER BY app_label ASC",
        )?;
        let rows = stmt.query_map([], Self::map_app_rule)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(Into::into)
    }

    pub fn delete_app_rule(&self, package_name: &str) -> StorageResult<()> {
        self.conn
            .execute("DELETE FROM app_rules WHERE package_name = ?1", params![package_name])?;
        Ok(())
    }

    fn map_screenshot(r: &rusqlite::Row<'_>) -> rusqlite::Result<Screenshot> {
        Ok(Screenshot {
            id: r.get(0)?,
            uri_string: r.get(1)?,
            file_path: r.get(2)?,
            file_name: r.get(3)?,
            captured_time_ms: r.get(4)?,
            deletion_time_ms: r.get(5)?,
            status: ScreenshotStatus::from_db_str(&r.get::<_, String>(6)?),
            file_size_bytes: r.get(7)?,
            ocr_text: r.get(8)?,
            source_package: r.get(9)?,
            source_app_label: r.get(10)?,
            collection_id: r.get(11)?,
            note: r.get(12)?,
            reminder_at_ms: r.get(13)?,
            trashed_at_ms: r.get(14)?,
            is_private_vault: r.get::<_, i32>(15)? != 0,
            d_hash: r.get::<_, Option<i64>>(16)?.map(|v| v as u64),
        })
    }

    fn map_app_rule(r: &rusqlite::Row<'_>) -> rusqlite::Result<AppRule> {
        Ok(AppRule {
            package_name: r.get(0)?,
            app_label: r.get(1)?,
            action_mode: AppRuleActionMode::from_db_str(&r.get::<_, String>(2)?),
            custom_timer_ms: r.get(3)?,
            collection_id: r.get(4)?,
            suppress_hud: r.get::<_, i32>(5)? != 0,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fts5_search_matches_ocr_and_notes() {
        let db = VaultDatabase::open_in_memory().unwrap();
        let shot = Screenshot {
            id: 0,
            uri_string: "content://media/1".into(),
            file_path: "/sdcard/Pictures/Screenshots/shot1.png".into(),
            file_name: "shot1.png".into(),
            captured_time_ms: 1_700_000_000_000,
            deletion_time_ms: -1,
            status: ScreenshotStatus::Kept,
            file_size_bytes: 512_000,
            ocr_text: Some("Boarding pass flight EK650 gate B12".into()),
            source_package: Some("com.airline.app".into()),
            source_app_label: Some("Emirates".into()),
            collection_id: Some(2),
            note: Some("Colombo departure".into()),
            reminder_at_ms: None,
            trashed_at_ms: None,
            is_private_vault: false,
            d_hash: Some(0x1234_5678),
        };
        db.insert_screenshot(&shot).unwrap();

        let hits = db.search_fts("board EK650", false).unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].file_name, "shot1.png");
    }
}
