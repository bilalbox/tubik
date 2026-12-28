package com.github.libretube.domain.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Holds each app's list of settings to what its code really reads. */
class AppSettingsSupportTest {
    private val root = File("..").canonicalFile
    private val settings: Map<String, SettingValue<*>> =
        AppSettings::class
            .java
            .methods
            .filter { SettingValue::class.java.isAssignableFrom(it.returnType) }
            .associate { it.name.removePrefix("get") to it.invoke(AppSettings) as SettingValue<*> }

    private val shared =
        SHARED.flatMap { kotlinIn("$it/src/commonMain") }
            .filterNot { "/domain/settings/" in it.path || "/shared/ui/settings/" in it.path }
    private val android = kotlinIn("app/src/main")
    private val desktop = kotlinIn("desktopApp/src/jvmMain")

    @Test
    fun `an app only lists settings that it reads`() {
        val inShared = readsIn(shared)
        assertEquals(emptySet<String>(), names(AppSettings.OnAndroid) - inShared - readsIn(android))
        assertEquals(emptySet<String>(), names(AppSettings.OnDesktop) - inShared - readsIn(desktop))
    }

    @Test
    fun `an app lists every setting that it reads`() {
        assertEquals(emptySet<String>(), readsIn(android) - names(AppSettings.OnAndroid))
        assertEquals(emptySet<String>(), readsIn(desktop) - names(AppSettings.OnDesktop))
        assertEquals(settings.keys, names(AppSettings.OnAndroid + AppSettings.OnDesktop))
    }

    @Test
    fun `settings are only read through AppSettings`() {
        val keysFile = "core-model/src/commonMain/kotlin/com/github/libretube/constants"
        val declared = root.resolve("$keysFile/PreferenceKeys.kt").readText()
        val keys = settings.values.map { it.key }.toSet()
        val constants =
            Regex("""const val (\w+)\s*=\s*"([^"]+)"""")
                .findAll(declared)
                .filter { it.groupValues[2] in keys }
                .joinToString("|") { it.groupValues[1] }
        val access = Regex("""(get|put)(String|Boolean)\(\s*(PreferenceKeys\.)?($constants)\b""")

        val direct =
            (shared + android + desktop).flatMap { file ->
                access.findAll(file.readText()).map { "${file.name}: ${it.groupValues[4]}" }
            }

        assertTrue(constants.isNotEmpty())
        assertEquals(emptyList<String>(), direct)
    }

    private fun kotlinIn(path: String): List<File> {
        val files = root.resolve(path).walk().filter { it.extension == "kt" }.toList()
        assertTrue("no sources in $path", files.isNotEmpty())
        return files
    }

    private fun names(supported: Set<SettingValue<*>>) =
        settings.filterValues { it in supported }.keys

    private fun readsIn(files: List<File>): Set<String> =
        files
            .flatMap { Reference.findAll(it.readText()).map { match -> match.groupValues[1] } }
            .map { Derived[it] ?: it }
            .filterTo(mutableSetOf()) { it in settings }

    private companion object {
        val SHARED =
            listOf(
                "core-data",
                "core-domain",
                "core-youtube",
                "core-player",
                "core-downloads",
                "shared-ui",
            )
        val Reference = Regex("""\bAppSettings\s*\.(\w+)""")
        val Derived = mapOf("seekStepMillis" to "SeekStep", "captionLanguage" to "CaptionLanguage")
    }
}
