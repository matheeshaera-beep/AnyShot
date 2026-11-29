package com.anyshot.app

import com.anyshot.app.data.AppRuleActionMode
import com.anyshot.app.data.AppRuleEntity
import com.anyshot.app.data.AppRuleResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRuleResolverTest {

    private val now = 1_700_000_000_000L

    @Test
    fun fallsBackToDefaultTimerWhenNoRuleExists() {
        val res = AppRuleResolver.resolve(rule = null, defaultAutoDeleteMinutes = 15L, nowMillis = now)
        assertEquals("PENDING", res.status)
        assertEquals(now + 15 * 60_000L, res.deletionTime)
        assertTrue(res.shouldShowHud)
        assertFalse(res.shouldAutoIndexOcr)
    }

    @Test
    fun alwaysKeepRuleMarksKeptAssignsCollectionAndIndexesOcr() {
        val bankRule = AppRuleEntity(
            packageName = "com.bank.mobile",
            appLabel = "Bank",
            actionMode = AppRuleActionMode.ALWAYS_KEEP,
            collectionId = 42L,
            suppressHud = false
        )
        val res = AppRuleResolver.resolve(bankRule, defaultAutoDeleteMinutes = 5L, nowMillis = now)
        assertEquals("KEPT", res.status)
        assertEquals(-1L, res.deletionTime)
        assertEquals(42L, res.collectionId)
        assertTrue(res.shouldShowHud)
        assertTrue(res.shouldAutoIndexOcr)
    }

    @Test
    fun customTimerRuleOverridesGlobalDefault() {
        val browserRule = AppRuleEntity(
            packageName = "com.android.chrome",
            appLabel = "Chrome",
            actionMode = AppRuleActionMode.CUSTOM_TIMER,
            customTimerMillis = 60 * 60_000L
        )
        val res = AppRuleResolver.resolve(browserRule, defaultAutoDeleteMinutes = 1L, nowMillis = now)
        assertEquals("PENDING", res.status)
        assertEquals(now + 60 * 60_000L, res.deletionTime)
        assertTrue(res.shouldShowHud)
    }

    @Test
    fun suppressHudRuleHidesOverlayForGames() {
        val gameRule = AppRuleEntity(
            packageName = "com.studio.game",
            appLabel = "Game",
            actionMode = AppRuleActionMode.SUPPRESS_HUD,
            suppressHud = true
        )
        val res = AppRuleResolver.resolve(gameRule, defaultAutoDeleteMinutes = 0L, nowMillis = now)
        assertFalse(res.shouldShowHud)
        assertEquals("PENDING", res.status)
    }
}
