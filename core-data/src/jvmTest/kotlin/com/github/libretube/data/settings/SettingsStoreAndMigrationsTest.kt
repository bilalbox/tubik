package com.github.libretube.data.settings

import com.github.libretube.constants.PreferenceKeys
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsStoreAndMigrationsTest {
    @Test
    fun `FileSettingsStore persists typed entries across reloads`() {
        val dir = createTempDirectory("tubik-settings-test")
        val file = dir.resolve("settings.json")

        val store = FileSettingsStore(file)
        store.putString("str", "hello")
        store.putBoolean("bool", true)
        store.putInt("int", 42)
        store.putLong("long", 9_000_000_000L)
        store.putFloat("float", 1.5f)
        store.putStringSet("set", setOf("a", "b"))

        val reloaded = FileSettingsStore(file)
        assertEquals("hello", reloaded.getString("str", ""))
        assertTrue(reloaded.getBoolean("bool", false))
        assertEquals(42, reloaded.getInt("int", 0))
        assertEquals(9_000_000_000L, reloaded.getLong("long", 0L))
        assertEquals(1.5f, reloaded.getFloat("float", 0f))
        assertEquals(setOf("a", "b"), reloaded.getStringSet("set", emptySet()))

        reloaded.remove("str")
        assertNull(FileSettingsStore(file).getStringOrNull("str"))
    }

    @Test
    fun `PreferenceMigrations upgrades v0 to v15 and is idempotent`() {
        val store =
            InMemorySettingsStore(
                mapOf(
                    "sponsor_category" to "visible",
                    PreferenceKeys.PLAYBACK_SPEED to "1.3F",
                    PreferenceKeys.NAVBAR_ITEMS to "3,0,-4,-5",
                    PreferenceKeys.START_FRAGMENT to 4,
                    "trending_category" to "music",
                    "legacy_subscriptions" to true,
                ),
            )

        PreferenceMigrations.migrate(store)

        assertEquals(15, store.getInt(PreferenceKeys.PREFERENCE_VERSION, 0))
        assertEquals("manual", store.getString("sponsor_category", ""))
        assertEquals("1.25", store.getString(PreferenceKeys.PLAYBACK_SPEED, ""))
        assertEquals("1,0,-2,-3", store.getString(PreferenceKeys.NAVBAR_ITEMS, ""))
        assertEquals(2, store.getInt(PreferenceKeys.START_FRAGMENT, -1))
        assertNull(store.getStringOrNull("trending_category"))
        assertNull(store.getAll()["legacy_subscriptions"])

        val snapshot = store.getAll()
        PreferenceMigrations.migrate(store)
        assertEquals(snapshot, store.getAll())
    }
}
