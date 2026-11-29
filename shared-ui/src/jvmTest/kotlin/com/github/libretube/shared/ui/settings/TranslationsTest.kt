package com.github.libretube.shared.ui.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationsTest {
    private val root = File("src/commonMain/composeResources")
    private val argument = Regex("""%(\d\$)?[a-zA-Z]""")

    private fun strings(folder: File): Map<String, String> {
        val document =
            DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(File(folder, "strings.xml"))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val node = nodes.item(it)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }

    @Test
    fun `translations only use known keys, matching arguments and unescaped text`() {
        val default = strings(File(root, "values"))
        val folders = checkNotNull(root.listFiles()).filter { it.name.startsWith("values-") }
        assertTrue("only ${folders.size} locales", folders.size >= 70)

        for (folder in folders) {
            for ((key, text) in strings(folder)) {
                val where = "${folder.name}/$key"
                val source = checkNotNull(default[key]) { "$where is not in the default locale" }
                assertEquals(where, arguments(source), arguments(text))
                assertTrue(where, text.none { it == '\\' } || "\\n" in text)
            }
        }
    }

    private fun arguments(text: String) = argument.findAll(text).map { it.value }.toSortedSet()
}
