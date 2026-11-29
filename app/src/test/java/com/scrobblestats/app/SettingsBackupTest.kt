package com.scrobblestats.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.Period
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings backup: everything comes back, credentials never leave, at least one period stays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SettingsBackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun exportAndRestore() = runBlocking {
        val s = SettingsRepository(ctx)
        s.setAccent(AccentScheme.GOLD)
        s.setLightMode(true)
        s.setVisiblePeriods(setOf(Period.D7, Period.ALL))
        s.setVisiblePeriods(emptySet()) // ignored: one must stay active
        s.setSyncInterval(6)
        s.setScrobbleEnabled(true)
        s.setPlayerAllowed("org.example.player", true)
        s.markPlayerSeen("org.other.app")
        s.setAutoCorrect(false)
        s.setInfoFields(listOf(InfoField.BPM, InfoField.ISRC), false)
        s.setStreakReminder(true)
        s.setWeeklyReport(true)
        s.rememberFriend("RuyAmaro"); s.rememberFriend("someone"); s.pinFriend("someone", true)

        val json = s.exportSettings().toString()
        assertFalse("no credentials in the backup", json.contains("api_key") || json.contains("session"))

        s.logout() // clears the account, keeps device settings
        assertFalse(s.scrobbleEnabled.first())
        assertTrue(s.friends.first().isEmpty())
        assertEquals(AccentScheme.GOLD, s.accent.first())
        assertEquals(setOf("org.example.player"), s.allowedPlayers.first())
        assertEquals(setOf(InfoField.BPM, InfoField.ISRC), s.disabledInfo.first())

        val n = s.importSettings(Json.parseToJsonElement(json) as JsonObject)
        assertTrue(n >= 12)
        assertEquals(AccentScheme.GOLD, s.accent.first())
        assertTrue(s.lightMode.first())
        assertEquals(setOf(Period.D7, Period.ALL), s.visiblePeriods.first())
        assertEquals(6, s.syncIntervalHours.first())
        assertTrue(s.scrobbleEnabled.first())
        assertEquals(setOf("org.example.player"), s.allowedPlayers.first())
        assertEquals(setOf("org.example.player", "org.other.app"), s.seenPlayers.first())
        assertFalse(s.autoCorrect.first())
        assertEquals(setOf(InfoField.BPM, InfoField.ISRC), s.disabledInfo.first())
        assertTrue(s.streakReminder.first() && s.weeklyReport.first())
        assertEquals(listOf("someone" to true, "RuyAmaro" to false), s.friends.first().map { it.name to it.pinned })
        assertTrue(ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("light_mode", false))
    }

    @Test fun rejectsForeignFiles() = runBlocking {
        val s = SettingsRepository(ctx)
        val result = runCatching { s.importSettings(Json.parseToJsonElement("""{"app":"Other","accent":"GOLD"}""") as JsonObject) }
        assertTrue(result.isFailure)
        // invalid values are skipped, valid ones applied
        val n = s.importSettings(Json.parseToJsonElement("""{"app":"ScrobbleStats","accent":"NOPE","visiblePeriods":["X"],"syncIntervalHours":99}""") as JsonObject)
        assertEquals(2, n)
        assertEquals(Period.entries.toSet(), s.visiblePeriods.first())
        assertEquals(24, s.syncIntervalHours.first())
    }
}
