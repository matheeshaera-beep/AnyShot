package com.anyshot.app.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Immutable
@Entity(
    tableName = "screenshots",
    indices = [Index(value = ["uriString"], unique = true)]
)
data class ScreenshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uriString: String,
    val filePath: String,
    val fileName: String,
    val capturedTime: Long,
    val deletionTime: Long, // -1 if kept forever or undecided without timer
    val status: String, // "PENDING", "KEPT", "TRASHED", "DELETED"
    val fileSizeBytes: Long = 0L,
    val ocrText: String? = null,
    val sourcePackage: String? = null,
    val sourceAppLabel: String? = null,
    val collectionId: Long? = null,
    val note: String? = null,
    val reminderAtMillis: Long? = null,
    val trashedAtMillis: Long? = null,
    val isPrivateVault: Boolean = false,
    val dHash: Long? = null
)

@Fts4(contentEntity = ScreenshotEntity::class)
@Entity(tableName = "screenshots_fts")
data class ScreenshotFtsEntity(
    val ocrText: String?,
    val note: String?,
    val sourceAppLabel: String?
)

@Immutable
@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconName: String,
    val colorToken: String
)

@Immutable
@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val actionMode: String, // "DEFAULT", "CUSTOM_TIMER", "ALWAYS_KEEP", "SUPPRESS_HUD"
    val customTimerMillis: Long = -1L,
    val collectionId: Long? = null,
    val suppressHud: Boolean = false
)

object AppRuleActionMode {
    const val DEFAULT = "DEFAULT"
    const val CUSTOM_TIMER = "CUSTOM_TIMER"
    const val ALWAYS_KEEP = "ALWAYS_KEEP"
    const val SUPPRESS_HUD = "SUPPRESS_HUD"
}

data class ResolvedCaptureRule(
    val status: String,
    val deletionTime: Long,
    val collectionId: Long?,
    val shouldShowHud: Boolean,
    val shouldAutoIndexOcr: Boolean
)

/**
 * Pure Kotlin resolver for applying per-app automation rules at capture time.
 */
object AppRuleResolver {
    fun resolve(
        rule: AppRuleEntity?,
        defaultAutoDeleteMinutes: Long,
        nowMillis: Long
    ): ResolvedCaptureRule {
        val defaultDeletionTime = if (defaultAutoDeleteMinutes > 0L) {
            nowMillis + (defaultAutoDeleteMinutes * 60_000L)
        } else {
            -1L
        }

        if (rule == null) {
            return ResolvedCaptureRule(
                status = "PENDING",
                deletionTime = defaultDeletionTime,
                collectionId = null,
                shouldShowHud = true,
                shouldAutoIndexOcr = false
            )
        }

        val showHud = !rule.suppressHud && rule.actionMode != AppRuleActionMode.SUPPRESS_HUD
        return when (rule.actionMode) {
            AppRuleActionMode.ALWAYS_KEEP -> ResolvedCaptureRule(
                status = "KEPT",
                deletionTime = -1L,
                collectionId = rule.collectionId,
                shouldShowHud = showHud,
                shouldAutoIndexOcr = true
            )
            AppRuleActionMode.CUSTOM_TIMER -> {
                val customDeletion = if (rule.customTimerMillis > 0L) {
                    nowMillis + rule.customTimerMillis
                } else {
                    defaultDeletionTime
                }
                ResolvedCaptureRule(
                    status = "PENDING",
                    deletionTime = customDeletion,
                    collectionId = rule.collectionId,
                    shouldShowHud = showHud,
                    shouldAutoIndexOcr = false
                )
            }
            AppRuleActionMode.SUPPRESS_HUD -> ResolvedCaptureRule(
                status = "PENDING",
                deletionTime = if (rule.customTimerMillis > 0L) nowMillis + rule.customTimerMillis else defaultDeletionTime,
                collectionId = rule.collectionId,
                shouldShowHud = false,
                shouldAutoIndexOcr = false
            )
            else -> ResolvedCaptureRule(
                status = "PENDING",
                deletionTime = if (rule.customTimerMillis > 0L) nowMillis + rule.customTimerMillis else defaultDeletionTime,
                collectionId = rule.collectionId,
                shouldShowHud = showHud,
                shouldAutoIndexOcr = false
            )
        }
    }
}

@Dao
interface ScreenshotDao {
    @Query("SELECT * FROM screenshots WHERE status != 'DELETED' ORDER BY capturedTime DESC")
    fun getAllActiveScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status != 'DELETED' AND isPrivateVault = 0 ORDER BY capturedTime DESC")
    fun getPublicScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status NOT IN ('DELETED', 'TRASHED') AND isPrivateVault = 1 ORDER BY capturedTime DESC")
    fun getPrivateVaultScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'PENDING' AND isPrivateVault = 0 ORDER BY capturedTime DESC")
    fun getPendingScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'KEPT' AND isPrivateVault = 0 ORDER BY capturedTime DESC")
    fun getKeptScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'KEPT' AND isPrivateVault = 0 ORDER BY capturedTime DESC")
    suspend fun getKeptScreenshotsList(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE status = 'TRASHED' AND isPrivateVault = 0 ORDER BY COALESCE(trashedAtMillis, capturedTime) DESC")
    fun getTrashedScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'TRASHED' AND isPrivateVault = 0 ORDER BY COALESCE(trashedAtMillis, capturedTime) DESC")
    suspend fun getTrashedScreenshotsList(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE (status = 'PENDING' OR status = 'TRASHED') AND deletionTime > 0 ORDER BY deletionTime ASC")
    fun getScheduledDeletions(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE (status = 'PENDING' OR status = 'TRASHED') AND deletionTime > 0 ORDER BY deletionTime ASC")
    suspend fun getScheduledDeletionsList(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE (status = 'PENDING' OR status = 'TRASHED') AND deletionTime > 0 AND deletionTime <= :nowMillis ORDER BY deletionTime ASC")
    suspend fun getOverdueDeletionsList(nowMillis: Long): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE reminderAtMillis IS NOT NULL AND reminderAtMillis > 0 AND status != 'DELETED'")
    suspend fun getPendingRemindersList(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE status = 'DELETED' ORDER BY capturedTime DESC")
    fun getDeletedHistory(): Flow<List<ScreenshotEntity>>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM screenshots WHERE status = 'DELETED'")
    fun getTotalBytesSaved(): Flow<Long>

    @Query("SELECT COUNT(*) FROM screenshots WHERE status = 'DELETED'")
    fun getTotalDeletedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshots WHERE status = 'KEPT' AND isPrivateVault = 0")
    fun getTotalKeptCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshots WHERE status = 'PENDING' AND deletionTime > 0 AND isPrivateVault = 0")
    fun getActiveTimerCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshots WHERE status = 'TRASHED' AND isPrivateVault = 0")
    fun getTrashedCount(): Flow<Int>

    @Query("SELECT * FROM screenshots WHERE uriString = :uri LIMIT 1")
    suspend fun getByUri(uri: String): ScreenshotEntity?

    @Query("SELECT * FROM screenshots WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScreenshotEntity?

    @Query(
        """
        SELECT screenshots.* FROM screenshots
        JOIN screenshots_fts ON screenshots.id = screenshots_fts.docid
        WHERE screenshots_fts MATCH :ftsQuery
          AND screenshots.status NOT IN ('DELETED', 'TRASHED')
          AND (:includePrivate = 1 OR screenshots.isPrivateVault = 0)
        ORDER BY screenshots.capturedTime DESC
        """
    )
    suspend fun searchByFts(ftsQuery: String, includePrivate: Boolean = false): List<ScreenshotEntity>

    @Query(
        """
        SELECT DISTINCT screenshots.* FROM screenshots
        LEFT JOIN collections ON screenshots.collectionId = collections.id
        WHERE screenshots.status NOT IN ('DELETED', 'TRASHED')
          AND (:includePrivate = 1 OR screenshots.isPrivateVault = 0)
          AND (
            screenshots.fileName LIKE :likeQuery
            OR screenshots.ocrText LIKE :likeQuery
            OR screenshots.note LIKE :likeQuery
            OR screenshots.sourceAppLabel LIKE :likeQuery
            OR collections.name LIKE :likeQuery
          )
        ORDER BY screenshots.capturedTime DESC
        """
    )
    suspend fun searchByMetadataLike(likeQuery: String, includePrivate: Boolean = false): List<ScreenshotEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(screenshot: ScreenshotEntity): Long

    @Query("UPDATE screenshots SET status = :status, deletionTime = :deletionTime, trashedAtMillis = NULL WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, deletionTime: Long)

    @Query("UPDATE screenshots SET status = 'TRASHED', deletionTime = :purgeTime, trashedAtMillis = :trashedAt, filePath = :updatedFilePath WHERE id = :id")
    suspend fun moveToTrash(id: Long, purgeTime: Long, trashedAt: Long, updatedFilePath: String)

    @Query("UPDATE screenshots SET status = :targetStatus, deletionTime = :deletionTime, trashedAtMillis = NULL, uriString = :uriString, filePath = :filePath WHERE id = :id")
    suspend fun restoreFromTrash(
        id: Long,
        targetStatus: String,
        deletionTime: Long,
        uriString: String,
        filePath: String
    )

    @Query("UPDATE screenshots SET ocrText = :ocrText WHERE id = :id")
    suspend fun updateOcrText(id: Long, ocrText: String?)

    @Query("UPDATE screenshots SET note = :note WHERE id = :id")
    suspend fun updateNote(id: Long, note: String?)

    @Query("UPDATE screenshots SET collectionId = :collectionId WHERE id = :id")
    suspend fun updateCollection(id: Long, collectionId: Long?)

    @Query("UPDATE screenshots SET reminderAtMillis = :reminderAtMillis WHERE id = :id")
    suspend fun updateReminder(id: Long, reminderAtMillis: Long?)

    @Query("UPDATE screenshots SET dHash = :dHash WHERE id = :id")
    suspend fun updateDHash(id: Long, dHash: Long?)

    @Query("UPDATE screenshots SET isPrivateVault = :isPrivate, filePath = :filePath, uriString = :uriString, status = :status, deletionTime = -1 WHERE id = :id")
    suspend fun updatePrivateVaultState(
        id: Long,
        isPrivate: Boolean,
        filePath: String,
        uriString: String,
        status: String
    )

    @Query("UPDATE screenshots SET filePath = :filePath, uriString = :uriString, fileSizeBytes = :fileSizeBytes WHERE id = :id")
    suspend fun updateFileLocation(id: Long, filePath: String, uriString: String, fileSizeBytes: Long)

    @Query("UPDATE screenshots SET status = 'KEPT', deletionTime = -1, trashedAtMillis = NULL WHERE status = 'PENDING' AND isPrivateVault = 0")
    suspend fun keepAllPending()

    @Query("UPDATE screenshots SET status = 'DELETED', deletionTime = -1, reminderAtMillis = NULL WHERE id = :id")
    suspend fun markDeleted(id: Long)

    @Query("DELETE FROM screenshots WHERE id = :id")
    suspend fun deleteRecord(id: Long)

    @Query("DELETE FROM screenshots WHERE isPrivateVault = 0 AND status != 'TRASHED'")
    suspend fun clearAll()
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY id ASC")
    fun getAllCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY id ASC")
    suspend fun getAllCollectionsList(): List<CollectionEntity>

    @Query("SELECT COUNT(*) FROM collections")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(collection: CollectionEntity): Long

    @Query("UPDATE screenshots SET collectionId = NULL WHERE collectionId = :id")
    suspend fun clearScreenshotsCollection(id: Long)

    @Query("UPDATE app_rules SET collectionId = NULL WHERE collectionId = :id")
    suspend fun clearRulesCollection(id: Long)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Transaction
    suspend fun deleteCollectionAndClearRefs(id: Long) {
        clearScreenshotsCollection(id)
        clearRulesCollection(id)
        deleteById(id)
    }
}

@Dao
interface AppRuleDao {
    @Query("SELECT * FROM app_rules ORDER BY appLabel ASC")
    fun getAllRules(): Flow<List<AppRuleEntity>>

    @Query("SELECT * FROM app_rules ORDER BY appLabel ASC")
    suspend fun getAllRulesList(): List<AppRuleEntity>

    @Query("SELECT * FROM app_rules WHERE packageName = :packageName LIMIT 1")
    suspend fun getRuleForPackage(packageName: String): AppRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AppRuleEntity)

    @Query("DELETE FROM app_rules WHERE packageName = :packageName")
    suspend fun deleteRule(packageName: String)
}

@Database(
    entities = [
        ScreenshotEntity::class,
        ScreenshotFtsEntity::class,
        CollectionEntity::class,
        AppRuleEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun screenshotDao(): ScreenshotDao
    abstract fun collectionDao(): CollectionDao
    abstract fun appRuleDao(): AppRuleDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE screenshots ADD COLUMN ocrText TEXT")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN sourcePackage TEXT")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN sourceAppLabel TEXT")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN collectionId INTEGER")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN note TEXT")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN reminderAtMillis INTEGER")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN trashedAtMillis INTEGER")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN isPrivateVault INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN dHash INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `collections` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `iconName` TEXT NOT NULL,
                        `colorToken` TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_rules` (
                        `packageName` TEXT NOT NULL,
                        `appLabel` TEXT NOT NULL,
                        `actionMode` TEXT NOT NULL,
                        `customTimerMillis` INTEGER NOT NULL,
                        `collectionId` INTEGER,
                        `suppressHud` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS `screenshots_fts`
                    USING FTS4(
                        `ocrText` TEXT,
                        `note` TEXT,
                        `sourceAppLabel` TEXT,
                        content=`screenshots`
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_screenshots_fts_BEFORE_UPDATE
                    BEFORE UPDATE ON `screenshots` BEGIN
                        DELETE FROM `screenshots_fts` WHERE `docid`=OLD.`rowid`;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_screenshots_fts_BEFORE_DELETE
                    BEFORE DELETE ON `screenshots` BEGIN
                        DELETE FROM `screenshots_fts` WHERE `docid`=OLD.`rowid`;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_screenshots_fts_AFTER_UPDATE
                    AFTER UPDATE ON `screenshots` BEGIN
                        INSERT INTO `screenshots_fts`(`docid`, `ocrText`, `note`, `sourceAppLabel`)
                        VALUES (NEW.`rowid`, NEW.`ocrText`, NEW.`note`, NEW.`sourceAppLabel`);
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_screenshots_fts_AFTER_INSERT
                    AFTER INSERT ON `screenshots` BEGIN
                        INSERT INTO `screenshots_fts`(`docid`, `ocrText`, `note`, `sourceAppLabel`)
                        VALUES (NEW.`rowid`, NEW.`ocrText`, NEW.`note`, NEW.`sourceAppLabel`);
                    END
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO `screenshots_fts`(`screenshots_fts`) VALUES('rebuild')")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Keep the newest row per uriString before adding the unique index
                db.execSQL(
                    """
                    DELETE FROM screenshots
                    WHERE id NOT IN (
                        SELECT MAX(id) FROM screenshots GROUP BY uriString
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_screenshots_uriString` ON `screenshots` (`uriString`)"
                )
            }
        }

        val DEFAULT_COLLECTIONS = listOf(
            CollectionEntity(name = "Receipts", iconName = "receipt", colorToken = "mint"),
            CollectionEntity(name = "Tickets", iconName = "ticket", colorToken = "amber"),
            CollectionEntity(name = "Study", iconName = "school", colorToken = "cyan"),
            CollectionEntity(name = "Memes", iconName = "mood", colorToken = "coral")
        )

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "anyshot_vault_db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigrationFrom(1, 2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
