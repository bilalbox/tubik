package com.github.libretube.shared.ui.settings

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Holds the shared pages to the keys, types and defaults of the original preference screens. */
class SettingsContractTest {
    private val platform = PlatformDefaults("P1", "P2", "P3")
    private val pages =
        listOf(
            generalPage(platform),
            historyPage(),
            appearancePage(platform),
            sponsorBlockPage(),
            playerPage(),
            audioVideoPage(),
            notificationsPage(),
        )

    @Test
    fun `every setting keeps its key, type, default, options and dependency`() {
        val expected =
            checkNotNull(javaClass.getResource("/settings-contract.txt")).readText().trim().lines()
        val actual = pages.flatMap { it.sections }.flatMap { it.rows }.map(::describe)

        assertEquals(expected.sorted().joinToString("\n"), actual.sorted().joinToString("\n"))
    }

    private fun describe(row: SettingsRow): String {
        val (kind, default, values) =
            when (row) {
                is SwitchRow -> Triple("switch", row.setting.default.toString(), "")
                is ChoiceRow -> Triple("choice", row.setting.default, row.options.values())
                is SliderRow ->
                    Triple(
                        "slider",
                        row.setting.default.toString(),
                        with(row.setting) { "${range.start}..${range.endInclusive}/$step" },
                    )
                is NumberRow -> Triple("number", row.setting.default.toString(), "")
                is TextRow -> Triple("text", row.setting.default, "")
                is TimeRow -> Triple("time", row.setting.default, "")
                is ColorRow ->
                    Triple(
                        "color",
                        "#%06X".format(Locale.ROOT, row.setting.default and 0xFFFFFF),
                        "",
                    )
                is ActionRow -> Triple("action", "", "")
            }
        val dependency = row.dependsOn?.let { (if (it.whenOn) "" else "!") + it.on.key }.orEmpty()
        return listOf(row.key, kind, default, values, dependency).joinToString("|")
    }

    private fun Options.values() =
        (this as? Options.Fixed)?.items?.joinToString(",") { it.value }.orEmpty()
}
