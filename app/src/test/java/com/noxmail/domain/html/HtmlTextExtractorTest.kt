package com.noxmail.domain.html

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTextExtractorTest {

    @Test
    fun `converts paragraphs breaks and lists into readable text`() {
        val html = """
            <html><head><title>Hidden</title><style>p { color: red; }</style></head>
            <body>
              <p>Hello&nbsp;<b>world</b></p>
              <p>Second&nbsp;line &amp; more</p>
              <ul><li>One</li><li>Two</li></ul>
              <div>A<br>B<hr>C</div>
              <script>alert('x')</script>
            </body></html>
        """.trimIndent()

        val text = HtmlTextExtractor.toPlainText(html)

        assertTrue(text.contains("Hello world"))
        assertTrue(text.contains("Second line & more"))
        assertTrue(text.contains("• One"))
        assertTrue(text.contains("• Two"))
        assertTrue(text.contains("A\nB"))
        assertTrue(text.contains("C"))
        assertFalse(text.contains("Hidden"))
        assertFalse(text.contains("color: red"))
        assertFalse(text.contains("alert"))
        assertFalse(text.contains("<"))
    }

    @Test
    fun `table cells are separated by spaces and rows by new lines`() {
        val text = HtmlTextExtractor.toPlainText("<table><tr><td>A</td><td>B</td></tr><tr><td>C</td><td>D</td></tr></table>")
        assertTrue(text.contains("A  B"))
        assertTrue(text.contains("C  D"))
        assertEquals(2, text.lines().count { it.isNotBlank() })
    }

    @Test
    fun `blank input produces empty output`() {
        assertEquals("", HtmlTextExtractor.toPlainText(""))
        assertEquals("", HtmlTextExtractor.toPlainText("   \n  "))
    }

    @Test
    fun `collapses excessive whitespace and trims lines`() {
        val text = HtmlTextExtractor.toPlainText("<p>a</p><p></p><p></p><p></p><p>b   </p>")
        assertEquals("a\n\nb", text)
    }
}
