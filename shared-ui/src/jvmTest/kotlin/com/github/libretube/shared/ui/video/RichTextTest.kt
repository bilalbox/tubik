package com.github.libretube.shared.ui.video

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTextTest {
    private val opened = mutableListOf<String>()
    private val links = Links(TextLinkStyles()) { opened += it }

    private fun AnnotatedString.links() = getLinkAnnotations(0, length)

    /** What is opened by clicking everything. */
    private fun AnnotatedString.clickAll(): List<String> {
        opened.clear()
        links().forEach {
            // a LinkAnnotation.Url would open by itself
            val link = it.item as LinkAnnotation.Clickable
            link.linkInteractionListener!!.onClick(link)
        }
        return opened.toList()
    }

    private fun html(text: String) = htmlText(text, links)

    @Test
    fun `links of HTML are only handed over`() {
        val text = html("See <a href=\"https://youtu.be/x?t=83&amp;a=b\"><b>1:23</b></a> now")
        assertEquals("See 1:23 now", text.text)
        assertEquals(listOf("https://youtu.be/x?t=83&a=b"), text.clickAll())
        assertEquals(4 to 8, text.links().single().let { it.start to it.end })
    }

    @Test
    fun `links of plain text are only handed over`() {
        val text = plainText("See https://a.example/b. Or (http://c.example)!", links)
        assertEquals(listOf("https://a.example/b", "http://c.example"), text.clickAll())
    }

    @Test
    fun `only web pages are links`() {
        listOf("javascript:alert(1)", "intent://x#Intent;end", "file:///x", "/hashtag/a", "")
            .forEach {
                val text = html("<a href=\"$it\">text</a>")
                assertEquals("text", text.text)
                assertTrue(it, text.links().isEmpty())
            }
        assertEquals(1, html("<A HREF='HTTPS://a.example'>text</A>").links().size)
    }

    @Test
    fun `line breaks, entities and characters beyond the basic plane are decoded`() {
        assertEquals("a\nb", html("a<br>b").text)
        assertEquals("a\nb", html("a<br/>b").text)
        assertEquals("a b", html("a\nb").text)
        assertEquals("< & > \" ' é 😀", html("&lt; &amp; &gt; &quot; &#39; &#xe9; &#128512;").text)
        assertEquals(
            "&unknown; &#xD800; &#0; &#9999999;",
            html("&unknown; &#xD800; &#0; &#9999999;").text,
        )
        // decoded once only
        assertEquals("&lt;", html("&amp;lt;").text)
    }

    @Test
    fun `broken HTML keeps its text`() {
        assertEquals("a < b and c > d", html("a < b and c > d").text)
        assertEquals("bold open", html("<b>bold <i>open").text)
        assertEquals("closed", html("closed</b></a>").text)
        assertEquals("ab c", html("<b>a<i>b</b> c</i>").text)
        assertEquals("text", html("<script src=x>text").text)
    }

    @Test
    fun `a description without tags is plain text`() {
        val text = descriptionText("One\nTwo & three https://a.example", links)
        assertEquals("One\nTwo & three https://a.example", text.text)
        assertEquals(1, text.links().size)
        assertEquals("a\nb", descriptionText("a<br>b", links).text)
    }
}
