package com.github.libretube.domain.update

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Releases are plain numbers here: the manifest of release 2 is "2". */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateRulesTest {
    private val settings = InMemorySettingsStore()
    private var released = 1
    private var online = true
    private var checks = 0
    private val offers = mutableListOf<Int>()

    private fun TestScope.rules(installed: Int = 1) =
        UpdateRules(
            settings = settings,
            newer = { raw -> raw.toInt().takeIf { it > installed } },
            versionOf = Int::toString,
            clockMillis = { START_MS + testScheduler.currentTime },
        )

    /** Opens the app for [open], closes it, and returns what it offered. */
    private fun TestScope.launchApp(installed: Int = 1, open: Duration = 1.minutes): List<Int> {
        offers.clear()
        val rules = rules(installed)
        val job = backgroundScope.launch {
            rules.watch(
                check = {
                    checks++
                    if (online) {
                        rules.recordCheck(released.toString().takeIf { released > installed })
                    }
                },
                offer = { offers += it },
            )
        }
        runCurrent()
        advanceTimeBy(open)
        job.cancel()
        return offers.toList()
    }

    @Test
    fun `a launch finds a release that came out since the last one`() = runTest {
        assertEquals(emptyList(), launchApp())
        released = 2
        advanceTimeBy(20.minutes)

        assertEquals(listOf(2), launchApp())
    }

    @Test
    fun `a quick restart offers the known release without checking again`() = runTest {
        released = 2
        launchApp()

        assertEquals(listOf(2), launchApp())
        assertEquals(1, checks)
    }

    @Test
    fun `a release that comes out while the app is open is found within hours`() = runTest {
        launchApp()
        released = 2
        // Within the gap, so the launch itself doesn't check.
        assertEquals(emptyList(), launchApp(open = 3.hours))
        advanceTimeBy(1.minutes)
        released = 3

        assertEquals(3, launchApp(open = 1.minutes).last())
        released = 4
        assertEquals(4, launchApp(open = 5.hours).last())
    }

    @Test
    fun `a dismissed release stays hidden, but a later one is offered`() = runTest {
        released = 2
        launchApp()
        rules().dismiss(2)
        advanceTimeBy(1.hours)
        assertEquals(emptyList(), launchApp())

        released = 3
        advanceTimeBy(1.hours)
        assertEquals(listOf(3), launchApp())
    }

    @Test
    fun `an installed release is no longer offered`() = runTest {
        released = 2
        launchApp()

        assertEquals(emptyList(), launchApp(installed = 2))
    }

    @Test
    fun `a failed check keeps the known release and is repeated at the next launch`() = runTest {
        released = 2
        launchApp()
        advanceTimeBy(1.hours)
        online = false
        assertEquals(2, launchApp().last())
        online = true
        launchApp()

        assertEquals(3, checks)
    }

    @Test
    fun `nothing is checked while automatic checks are off`() = runTest {
        rules().autoCheckEnabled = false
        launchApp(open = 10.hours)

        assertEquals(0, checks)
    }

    @Test
    fun `a clock that was set back doesn't stop the checks`() = runTest {
        settings.putLong(
            PreferenceKeys.LAST_UPDATE_CHECK_TIMESTAMP,
            START_MS + 48.hours.inWholeMilliseconds,
        )
        launchApp()

        assertEquals(1, checks)
    }

    @Test
    fun `each release is notified once, unless notifications are off`() = runTest {
        val rules = rules()
        assertTrue(rules.shouldNotify(2))
        rules.markNotified(2)
        assertFalse(rules.shouldNotify(2))
        assertTrue(rules.shouldNotify(3))

        settings.putBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, false)
        assertFalse(rules.shouldNotify(3))
    }

    private companion object {
        const val START_MS = 1_800_000_000_000L
    }
}
