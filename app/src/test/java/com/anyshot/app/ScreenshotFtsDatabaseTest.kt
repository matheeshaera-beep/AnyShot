package com.anyshot.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anyshot.app.data.AppDatabase
import com.anyshot.app.data.AppRuleActionMode
import com.anyshot.app.data.AppRuleEntity
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ScreenshotRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenshotFtsDatabaseTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: ScreenshotRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ScreenshotRepository(db.screenshotDao(), db.collectionDao(), db.appRuleDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun ftsSearchMatchesOcrTextNotesSourceAppAndCollectionName() = runTest {
        val receiptsId = repository.insertCollection(
            CollectionEntity(name = "Receipts", iconName = "receipt", colorToken = "mint")
        )

        repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://media/external/images/media/1",
                filePath = "/storage/emulated/0/Pictures/Screenshots/shot_1.png",
                fileName = "shot_1.png",
                capturedTime = 1_700_000_001_000L,
                deletionTime = -1L,
                status = "KEPT",
                ocrText = "Flight boarding pass Gate B14 Seat 12A",
                sourcePackage = "com.airline.app",
                sourceAppLabel = "Delta Air",
                note = "Return trip confirmation"
            )
        )
        repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://media/external/images/media/2",
                filePath = "/storage/emulated/0/Pictures/Screenshots/shot_2.png",
                fileName = "shot_2.png",
                capturedTime = 1_700_000_002_000L,
                deletionTime = -1L,
                status = "KEPT",
                ocrText = "Coffee Espresso Total $5.50",
                sourcePackage = "com.coffee.pos",
                sourceAppLabel = "Cafe POS",
                collectionId = receiptsId
            )
        )

        val ocrHits = repository.searchScreenshots("boarding")
        assertEquals(1, ocrHits.size)
        assertEquals("shot_1.png", ocrHits.first().fileName)

        val noteHits = repository.searchScreenshots("confirmation")
        assertEquals(1, noteHits.size)
        assertEquals("shot_1.png", noteHits.first().fileName)

        val appHits = repository.searchScreenshots("Delta")
        assertEquals(1, appHits.size)
        assertEquals("shot_1.png", appHits.first().fileName)

        val collectionHits = repository.searchScreenshots("Receipts")
        assertEquals(1, collectionHits.size)
        assertEquals("shot_2.png", collectionHits.first().fileName)

        val directFts = db.screenshotDao().searchByFts("Espresso*", includePrivate = false)
        assertTrue(directFts.any { it.fileName == "shot_2.png" })
    }

    @Test
    fun includePrivateSearchReturnsBothPublicAndPrivateItems() = runTest {
        repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://media/external/images/media/10",
                filePath = "/storage/emulated/0/Pictures/Screenshots/public_passport.png",
                fileName = "public_passport.png",
                capturedTime = 1_700_000_010_000L,
                deletionTime = -1L,
                status = "KEPT",
                ocrText = "Passport itinerary summary",
                isPrivateVault = false
            )
        )
        repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://com.anyshot.app.fileprovider/private_vault/vault_11.png",
                filePath = "/data/user/0/com.anyshot.app/files/private_vault/vault_11.png",
                fileName = "private_passport.png",
                capturedTime = 1_700_000_011_000L,
                deletionTime = -1L,
                status = "KEPT",
                ocrText = "Passport number confidential",
                isPrivateVault = true
            )
        )

        val publicOnly = repository.searchScreenshots("Passport", includePrivate = false)
        assertEquals(1, publicOnly.size)
        assertEquals("public_passport.png", publicOnly.first().fileName)

        val allMatches = repository.searchScreenshots("Passport", includePrivate = true)
        assertEquals(2, allMatches.size)
        assertTrue(allMatches.any { it.fileName == "public_passport.png" })
        assertTrue(allMatches.any { it.fileName == "private_passport.png" })
    }

    @Test
    fun duplicateUriInsertIsIgnoredAndDeleteCollectionClearsReferences() = runTest {
        val colId = repository.insertCollection(
            CollectionEntity(name = "Travel", iconName = "flight", colorToken = "cyan")
        )
        val firstId = repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://media/external/images/media/99",
                filePath = "/storage/emulated/0/Pictures/Screenshots/dup.png",
                fileName = "dup.png",
                capturedTime = 1_700_000_020_000L,
                deletionTime = -1L,
                status = "KEPT",
                collectionId = colId
            )
        )
        val duplicateId = repository.insertScreenshot(
            ScreenshotEntity(
                uriString = "content://media/external/images/media/99",
                filePath = "/storage/emulated/0/Pictures/Screenshots/dup.png",
                fileName = "dup.png",
                capturedTime = 1_700_000_021_000L,
                deletionTime = -1L,
                status = "KEPT",
                collectionId = colId
            )
        )
        assertTrue(firstId > 0L)
        assertEquals(-1L, duplicateId)

        repository.upsertAppRule(
            AppRuleEntity(
                packageName = "com.travel.app",
                appLabel = "TravelApp",
                actionMode = AppRuleActionMode.ALWAYS_KEEP,
                collectionId = colId
            )
        )

        repository.deleteCollection(colId)

        val shotAfter = repository.getScreenshotById(firstId)
        val ruleAfter = repository.getAppRule("com.travel.app")
        assertNull(shotAfter?.collectionId)
        assertNull(ruleAfter?.collectionId)
    }
}
