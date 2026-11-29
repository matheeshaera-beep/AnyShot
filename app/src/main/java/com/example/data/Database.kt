package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Immutable
@Entity(
    tableName = "screenshots",
    indices = [
        Index(value = ["status"]),
        Index(value = ["deletionTime"]),
        Index(value = ["uriString"]),
        Index(value = ["capturedTime"])
    ]
)
data class ScreenshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uriString: String,
    val filePath: String,
    val fileName: String,
    val capturedTime: Long,
    val deletionTime: Long, // epoch millis when file should be deleted, or -1 for manual/keep
    val status: String, // "PENDING", "DELETED", "KEPT"
    val fileSizeBytes: Long = 0L
)

@Dao
interface ScreenshotDao {
    @Query("SELECT * FROM screenshots ORDER BY capturedTime DESC")
    fun getAllScreenshotsFlow(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'PENDING' ORDER BY CASE WHEN deletionTime <= 0 THEN 1 ELSE 0 END, deletionTime ASC, capturedTime DESC")
    fun getPendingDeletionsFlow(): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE status = 'PENDING'")
    suspend fun getPendingDeletions(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE id = :id LIMIT 1")
    suspend fun getScreenshotById(id: Long): ScreenshotEntity?

    @Query("SELECT * FROM screenshots WHERE uriString = :uriString LIMIT 1")
    suspend fun getScreenshotByUri(uriString: String): ScreenshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScreenshot(screenshot: ScreenshotEntity): Long

    @Query("UPDATE screenshots SET status = :status, deletionTime = :deletionTime WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, deletionTime: Long)

    @Query("UPDATE screenshots SET status = 'KEPT', deletionTime = -1 WHERE status = 'PENDING'")
    suspend fun keepAllPending(): Int

    @Query("DELETE FROM screenshots WHERE id = :id")
    suspend fun deleteRecordById(id: Long)

    @Query("DELETE FROM screenshots")
    suspend fun clearAll()
}

@Database(entities = [ScreenshotEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun screenshotDao(): ScreenshotDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "screenshot_manager_db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
