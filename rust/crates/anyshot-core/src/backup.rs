use crate::model::{AppRule, AppSettings, Collection, Screenshot};
use serde::{Deserialize, Serialize};
use std::io::{Read, Write};
use thiserror::Error;
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

#[derive(Debug, Error)]
pub enum BackupError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("ZIP error: {0}")]
    Zip(#[from] zip::result::ZipError),
    #[error("JSON error: {0}")]
    Json(#[from] serde_json::Error),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VaultBackupManifest {
    pub schema_version: u32,
    pub exported_at_ms: i64,
    pub settings: AppSettings,
    pub collections: Vec<Collection>,
    pub app_rules: Vec<AppRule>,
    pub screenshots: Vec<Screenshot>,
}

/// Writes an offline compressed ZIP backup of the vault metadata & settings.
pub fn export_backup_zip<W: Write + std::io::Seek>(
    writer: W,
    manifest: &VaultBackupManifest,
) -> Result<(), BackupError> {
    let mut zip = ZipWriter::new(writer);
    let options = SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);
    zip.start_file("anyshot_manifest.json", options)?;
    let json = serde_json::to_vec_pretty(manifest)?;
    zip.write_all(&json)?;
    zip.finish()?;
    Ok(())
}

/// Reads an offline ZIP backup archive back into a `VaultBackupManifest`.
pub fn import_backup_zip<R: Read + std::io::Seek>(
    reader: R,
) -> Result<VaultBackupManifest, BackupError> {
    let mut archive = ZipArchive::new(reader)?;
    let mut file = archive.by_name("anyshot_manifest.json")?;
    let mut buf = Vec::new();
    file.read_to_end(&mut buf)?;
    let manifest: VaultBackupManifest = serde_json::from_slice(&buf)?;
    Ok(manifest)
}
