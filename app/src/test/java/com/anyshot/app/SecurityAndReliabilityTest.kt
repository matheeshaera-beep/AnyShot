package com.anyshot.app

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anyshot.app.data.AppDatabase
import com.anyshot.app.data.AppRuleActionMode
import com.anyshot.app.data.BackupSyncManager
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.service.ScreenshotDetector
import com.anyshot.app.service.ZeroBatteryEngine
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndReliabilityTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: ScreenshotRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ScreenshotRepository(db.screenshotDao(), db.collectionDao(), db.appRuleDao())
        ScreenshotDetector.resetDeduplicationForTesting()
    }

    @After
    fun tearDown() {
        db.close()
        ScreenshotDetector.resetDeduplicationForTesting()
    }

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun backupRestoreRejectsZipEntryPathTraversal() = runTest {
        val maliciousZip = buildZipBytes(
            listOf(
                "images/../../evil.png" to byteArrayOf(1, 2, 3),
                "metadata.json" to """{"formatVersion":2,"screenshots":[]}""".toByteArray()
            )
        )

        val result = BackupSyncManager.restoreFromInputStream(
            context = context,
            input = ByteArrayInputStream(maliciousZip),
            repository = repository
        )

        assertFalse("Path traversal zip entry must be rejected", result.success)
        assertFalse(File(context.cacheDir, "evil.png").exists())
    }

    @Test
    fun backupRestoreRejectsMetadataEntryFileNameTraversal() = runTest {
        val secretFile = File(DeletionStrategy.getPrivateVaultDir(context), "secret_shot.png").apply {
            writeBytes(byteArrayOf(9, 8, 7, 6))
        }
        val metadata = JSONObject().apply {
            put("formatVersion", 2)
            put(
                "screenshots",
                JSONArray().put(
                    JSONObject().apply {
                        put("entryFileName", "../../files/private_vault/secret_shot.png")
                        put("fileName", "stolen.png")
                    }
                )
            )
        }
        val zipBytes = buildZipBytes(
            listOf("metadata.json" to metadata.toString().toByteArray(Charsets.UTF_8))
        )

        var galleryWriterCalled = false
        val result = BackupSyncManager.restoreFromInputStream(
            context = context,
            input = ByteArrayInputStream(zipBytes),
            repository = repository,
            galleryWriter = { _, _ ->
                galleryWriterCalled = true
                "content://media/external/images/media/999" to "/tmp/stolen.png"
            }
        )

        assertFalse("Metadata entryFileName escape must be rejected", result.success)
        assertFalse("Gallery writer must never be invoked for escaped path", galleryWriterCalled)
        secretFile.delete()
    }

    @Test
    fun backupRestoreRejectsOversizedZipBombEntry() = runTest {
        val largePayload = ByteArray(2048) { 42 }
        val zipBytes = buildZipBytes(
            listOf(
                "images/0_huge.png" to largePayload,
                "metadata.json" to """{"formatVersion":2,"screenshots":[]}""".toByteArray()
            )
        )

        val result = BackupSyncManager.restoreFromInputStream(
            context = context,
            input = ByteArrayInputStream(zipBytes),
            repository = repository,
            maxEntryBytes = 512L,
            maxTotalBytes = 1024L
        )

        assertFalse("Archive exceeding byte limit must fail safely", result.success)
    }

    @Test
    fun backupRestoreImportsValidArchiveCollectionsRulesAndScreenshots() = runTest {
        val metadata = JSONObject().apply {
            put("formatVersion", 2)
            put(
                "collections",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", 77L)
                        put("name", "Invoices")
                        put("iconName", "receipt")
                        put("colorToken", "mint")
                    }
                )
            )
            put(
                "appRules",
                JSONArray().put(
                    JSONObject().apply {
                        put("packageName", "com.bank.app")
                        put("appLabel", "MyBank")
                        put("actionMode", AppRuleActionMode.ALWAYS_KEEP)
                        put("customTimerMillis", -1L)
                        put("collectionId", 77L)
                        put("suppressHud", false)
                    }
                )
            )
            put(
                "screenshots",
                JSONArray().put(
                    JSONObject().apply {
                        put("entryFileName", "0_invoice.png")
                        put("fileName", "invoice.png")
                        put("capturedTime", 1_700_000_500_000L)
                        put("fileSizeBytes", 128L)
                        put("ocrText", "Invoice #404 Paid")
                        put("collectionId", 77L)
                        put("note", "Q4 tax")
                    }
                )
            )
        }
        val zipBytes = buildZipBytes(
            listOf(
                "images/0_invoice.png" to byteArrayOf(1, 2, 3, 4),
                "metadata.json" to metadata.toString().toByteArray(Charsets.UTF_8)
            )
        )

        val result = BackupSyncManager.restoreFromInputStream(
            context = context,
            input = ByteArrayInputStream(zipBytes),
            repository = repository,
            galleryWriter = { _, displayName ->
                "content://media/external/images/media/501" to "/storage/emulated/0/Pictures/Screenshots/$displayName"
            }
        )

        assertTrue("Valid backup should restore cleanly", result.success)
        assertEquals(1, result.count)

        val restoredCol = repository.getAllCollectionsList().first { it.name == "Invoices" }
        val restoredRule = repository.getAppRule("com.bank.app")
        val restoredShot = repository.getScreenshotByUri("content://media/external/images/media/501")

        assertEquals(restoredCol.id, restoredRule?.collectionId)
        assertEquals(restoredCol.id, restoredShot?.collectionId)
        assertEquals("Invoice #404 Paid", restoredShot?.ocrText)
    }

    @Test
    fun deletionStrategyNeverReportsCompletedWhenSourceIsMissing() = runTest {
        val missingPrivate = ScreenshotEntity(
            id = 41L,
            uriString = "content://com.anyshot.app.fileprovider/private_vault/missing.png",
            filePath = File(DeletionStrategy.getPrivateVaultDir(context), "missing.png").absolutePath,
            fileName = "missing.png",
            capturedTime = 1_700_000_000_000L,
            deletionTime = -1L,
            status = "KEPT",
            isPrivateVault = true
        )

        val (trashOutcome, _) = DeletionStrategy.stageToSoftTrash(context, missingPrivate)
        assertTrue("Missing private file must fail soft trash", trashOutcome is DeletionOutcome.Failed)

        val (restoreOutcome, _, _) = DeletionStrategy.restoreFromSoftTrash(context, missingPrivate)
        assertTrue("Unrestorable item must fail restore", restoreOutcome is DeletionOutcome.Failed)

        val realInternal = File(DeletionStrategy.getPrivateVaultDir(context), "real_42.png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val presentPrivate = missingPrivate.copy(id = 42L, filePath = realInternal.absolutePath)
        val permOutcome = DeletionStrategy.deletePermanently(context, listOf(presentPrivate))
        assertTrue(permOutcome is DeletionOutcome.Completed)
        assertEquals(listOf(42L), (permOutcome as DeletionOutcome.Completed).affectedIds)
        assertFalse(realInternal.exists())
    }

    @Test
    fun screenshotDetectorInFlightClaimsPreventDuplicateProcessing() {
        val uri = "content://media/external/images/media/777"
        assertTrue(ScreenshotDetector.claimUriInFlight(uri))
        assertFalse("Second concurrent claim must be rejected", ScreenshotDetector.claimUriInFlight(uri))

        ScreenshotDetector.releaseUriInFlight(uri)
        assertTrue("Claim after release should succeed", ScreenshotDetector.claimUriInFlight(uri))

        ScreenshotDetector.markUriProcessed(uri)
        assertFalse("Already processed URI must be rejected", ScreenshotDetector.claimUriInFlight(uri))
    }

    @Test
    fun migration3To5PreservesRowsAndDeduplicatesUriStrings() = runTest {
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a v3 schema database manually
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { rawDb ->
            rawDb.version = 3
            rawDb.execSQL(
                """
                CREATE TABLE `screenshots` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `uriString` TEXT NOT NULL,
                    `filePath` TEXT NOT NULL,
                    `fileName` TEXT NOT NULL,
                    `capturedTime` INTEGER NOT NULL,
                    `deletionTime` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `fileSizeBytes` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            // Insert two duplicate rows with the same uriString + one distinct row
            rawDb.execSQL(
                """
                INSERT INTO screenshots (id, uriString, filePath, fileName, capturedTime, deletionTime, status, fileSizeBytes)
                VALUES
                  (1, 'content://media/external/images/media/dup', '/tmp/a.png', 'a.png', 1000, -1, 'KEPT', 100),
                  (2, 'content://media/external/images/media/dup', '/tmp/a.png', 'a.png', 2000, -1, 'KEPT', 100),
                  (3, 'content://media/external/images/media/uniq', '/tmp/b.png', 'b.png', 3000, -1, 'KEPT', 200)
                """.trimIndent()
            )
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        try {
            val kept = migratedDb.screenshotDao().getKeptScreenshotsList()
            assertEquals("Duplicate uriString rows should be deduplicated", 2, kept.size)
            assertEquals(2L, kept.first { it.uriString.endsWith("/dup") }.id)
            assertEquals(3L, kept.first { it.uriString.endsWith("/uniq") }.id)

            // Verify unique index enforces ignore on subsequent duplicate inserts
            val dupInsert = migratedDb.screenshotDao().insert(
                ScreenshotEntity(
                    uriString = "content://media/external/images/media/dup",
                    filePath = "/tmp/a.png",
                    fileName = "a.png",
                    capturedTime = 4000,
                    deletionTime = -1,
                    status = "KEPT"
                )
            )
            assertEquals(-1L, dupInsert)
        } finally {
            migratedDb.close()
            dbFile.delete()
            File(dbFile.path + "-wal").delete()
            File(dbFile.path + "-shm").delete()
        }
    }

    @Test
    fun matchesScreenshotHeuristicRejectsAnyShotEditedAndRestoredFiles() {
        assertFalse(
            "anyshot_edited_* must be rejected even inside Pictures/Screenshots",
            ScreenshotDetector.matchesScreenshotHeuristic(
                name = "anyshot_edited_1700000000.png",
                path = "/storage/emulated/0/Pictures/Screenshots/anyshot_edited_1700000000.png",
                bucket = "Screenshots",
                relativePath = "Pictures/Screenshots/"
            )
        )
        assertFalse(
            "anyshot_restored_* must be rejected even inside Pictures/Screenshots",
            ScreenshotDetector.matchesScreenshotHeuristic(
                name = "anyshot_restored_1700000000.png",
                path = "/storage/emulated/0/Pictures/Screenshots/anyshot_restored_1700000000.png",
                bucket = "Screenshots",
                relativePath = "Pictures/Screenshots/"
            )
        )
        assertTrue(
            "Standard Screenshot_* must be accepted",
            ScreenshotDetector.matchesScreenshotHeuristic(
                name = "Screenshot_20261202-120000.png",
                path = "/storage/emulated/0/Pictures/Screenshots/Screenshot_20261202-120000.png",
                bucket = "Screenshots",
                relativePath = "Pictures/Screenshots/"
            )
        )
        assertTrue(
            "OEM screencapture/screen_shot variants must be accepted",
            ScreenshotDetector.matchesScreenshotHeuristic(
                name = "ScreenCapture_01.png",
                path = "/storage/emulated/0/DCIM/Camera/ScreenCapture_01.png",
                bucket = "Camera",
                relativePath = "DCIM/Camera/"
            )
        )
    }

    @Test
    fun zeroBatteryEngineWatcherUsesHighPriorityAndDeduplicatesCleanly() {
        assertEquals("com.anyshot.app.action.HOOK_SCREENSHOT_SAVED", ZeroBatteryEngine.ACTION_HOOK_SCREENSHOT_SAVED)
        assertEquals(4108, ZeroBatteryEngine.alternateTriggerJobId(4107))
        assertEquals(4107, ZeroBatteryEngine.alternateTriggerJobId(4108))

        ZeroBatteryEngine.armZeroBatteryWatcher(context, jobId = 4107, cancelAlternate = false)
        ZeroBatteryEngine.armZeroBatteryWatcher(context, jobId = 4108, cancelAlternate = false)

        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val jobsBefore = scheduler.allPendingJobs.filter { it.id == 4107 || it.id == 4108 }
        assertEquals(2, jobsBefore.size)
        assertEquals(JobInfo.PRIORITY_HIGH, jobsBefore.first().priority)

        ZeroBatteryEngine.deduplicateArmedWatchers(context, keepJobId = 4108)
        val jobsAfter = scheduler.allPendingJobs.filter { it.id == 4107 || it.id == 4108 }
        assertEquals(1, jobsAfter.size)
        assertEquals(4108, jobsAfter.first().id)

        ZeroBatteryEngine.disarmZeroBatteryWatcher(context)
        assertFalse(ZeroBatteryEngine.refreshArmedState(context))
    }
}
