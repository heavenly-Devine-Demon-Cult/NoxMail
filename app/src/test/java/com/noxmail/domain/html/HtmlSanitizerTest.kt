package com.noxmail.domain.html

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlSanitizerTest {

    @Test
    fun `keeps benign formatting and adds noopener rel to links`() {
        val html = """<p style="color:#333">Hello <b>world</b> <a href="https://example.test/a?x=1&amp;y=2">link</a></p>"""

        val clean = HtmlSanitizer.sanitize(html)

        assertTrue(clean.contains("""<p style="color:#333">"""))
        assertTrue(clean.contains("<b>world</b>"))
        assertTrue(clean.contains("""<a href="https://example.test/a?x=1&amp;y=2" rel="noopener noreferrer nofollow">"""))
        assertTrue(clean.endsWith("</p>"))
    }

    @Test
    fun `removes script tags together with their content`() {
        val clean = HtmlSanitizer.sanitize("""<p>before</p><script>alert('xss')</script><p>after</p>""")
        assertFalse(clean.contains("script", ignoreCase = true))
        assertFalse(clean.contains("alert"))
        assertTrue(clean.contains("<p>before</p>"))
        assertTrue(clean.contains("<p>after</p>"))
    }

    @Test
    fun `removes event handler attributes`() {
        val clean = HtmlSanitizer.sanitize("""<img src="https://img.test/a.png" onerror="alert(1)" onclick="evil()"><p onmouseover="x">text</p>""")
        assertFalse(clean.contains("onerror", ignoreCase = true))
        assertFalse(clean.contains("onclick", ignoreCase = true))
        assertFalse(clean.contains("onmouseover", ignoreCase = true))
        assertTrue(clean.contains("""src="https://img.test/a.png""""))
    }

    @Test
    fun `blocks javascript links including entity and whitespace obfuscation`() {
        val variants = listOf(
            """<a href="javascript:alert(1)">a</a>""",
            """<a href="JaVaScRiPt:alert(1)">a</a>""",
            """<a href="java&#115;cript:alert(1)">a</a>""",
            """<a href="java&#x0A;script:alert(1)">a</a>""",
            """<a href="  javascript:alert(1)">a</a>""",
            """<a href="data:text/html;base64,PHNjcmlwdD4=">a</a>""",
            """<a href="vbscript:msgbox(1)">a</a>""",
            """<a href="//evil.test">a</a>""",
            """<a href="relative/path">a</a>""",
        )
        for (html in variants) {
            val clean = HtmlSanitizer.sanitize(html)
            assertFalse("href survived in: $html -> $clean", clean.contains("href="))
            assertTrue("link text should remain for: $html", clean.contains("a>") || clean.contains("</a>"))
            assertFalse(clean.contains("javascript", ignoreCase = true))
            assertFalse(clean.contains("vbscript", ignoreCase = true))
        }
    }

    @Test
    fun `allows raster data images and http images but rejects svg and html data urls`() {
        val png = "data:image/png;base64,iVBORw0KGgo="
        val clean = HtmlSanitizer.sanitize(
            """<img src="$png" alt="logo"><img src="http://img.test/a.jpg"><img src="data:image/svg+xml;base64,PHN2Zz4="><img src="data:text/html,<b>x</b>">""",
        )
        assertTrue(clean.contains("""src="$png""""))
        assertTrue(clean.contains("""src="http://img.test/a.jpg""""))
        assertFalse(clean.contains("svg"))
        assertFalse(clean.contains("text/html"))
    }

    @Test
    fun `removes active and embedding elements`() {
        val html = """
            <p>ok</p>
            <iframe src="https://evil.test">frame</iframe>
            <object data="x">obj</object>
            <embed src="x">
            <svg><script>alert(1)</script></svg>
            <math><mi>x</mi></math>
            <form action="https://evil.test"><input name="q"><button>go</button></form>
            <meta http-equiv="refresh" content="0;url=https://evil.test">
            <link rel="stylesheet" href="https://evil.test/x.css">
            <base href="https://evil.test/">
        """.trimIndent()

        val clean = HtmlSanitizer.sanitize(html)

        assertTrue(clean.contains("<p>ok</p>"))
        for (forbidden in listOf("iframe", "object", "embed", "svg", "math", "form", "input", "button", "meta", "link", "base", "script", "alert")) {
            assertFalse("Expected '$forbidden' to be removed from: $clean", clean.contains(forbidden, ignoreCase = true))
        }
        // Text inside dropped wrappers like <form>/<button> is harmless and may remain.
        assertFalse(clean.contains("evil.test"))
        assertFalse(clean.contains("frame"))
        assertFalse(clean.contains("obj"))
    }

    @Test
    fun `strips dangerous css from style attributes and style tags`() {
        val html = """
            <p style="background:url(javascript:alert(1)); color:red">a</p>
            <p style="color:red">keep</p>
            <p style="width:expression(alert(1))">b</p>
            <p style="behavior:url(x.htc)">c</p>
            <style>@import url('https://evil.test/x.css'); body { background: url(https://evil.test/a.png); } </style>
        """.trimIndent()

        val clean = HtmlSanitizer.sanitize(html)

        assertFalse(clean.contains("javascript:", ignoreCase = true))
        assertFalse(clean.contains("expression", ignoreCase = true))
        assertFalse(clean.contains("behavior", ignoreCase = true))
        assertFalse(clean.contains("@import", ignoreCase = true))
        assertTrue(clean.contains("color:red"))
        // The remaining CSS still carries the remote URL but the WebView blocks it by default.
        assertTrue(HtmlSanitizer.containsRemoteResources(clean))
    }

    @Test
    fun `drops style attribute that attempts to break out of the style element`() {
        val clean = HtmlSanitizer.sanitize("""<span style="x</style><script>alert(1)</script>">t</span>""")
        assertFalse(clean.contains("script"))
        assertFalse(clean.contains("<style"))
        assertTrue(clean.contains("<span>t</span>"))
    }

    @Test
    fun `removes comments doctype and processing instructions`() {
        val clean = HtmlSanitizer.sanitize("""<!DOCTYPE html><!-- secret --><?xml version="1.0"?><p>text</p>""")
        assertEquals("<p>text</p>", clean)
    }

    @Test
    fun `escapes stray less-than characters and drops unknown wrapper tags`() {
        val clean = HtmlSanitizer.sanitize("""a < b <o:p>inside</o:p> 3 < 4""")
        assertEquals("a &lt; b inside 3 &lt; 4", clean)
    }

    @Test
    fun `nested same-name disallowed elements are fully skipped`() {
        val clean = HtmlSanitizer.sanitize("""<script>if (a < b) { x() }</script><p>ok</p>""")
        // The '<' inside script content must not confuse the skip logic.
        assertTrue(clean.contains("<p>ok</p>"))
        assertFalse(clean.contains("script"))
    }

    @Test
    fun `containsRemoteResources detects remote images, protocol-relative urls and css urls`() {
        assertTrue(HtmlSanitizer.containsRemoteResources("""<img src="https://x.test/a.png">"""))
        assertTrue(HtmlSanitizer.containsRemoteResources("""<img src="http://x.test/a.png">"""))
        assertTrue(HtmlSanitizer.containsRemoteResources("""<img src="//x.test/a.png">"""))
        assertTrue(HtmlSanitizer.containsRemoteResources("""<td background="https://x.test/bg.png">"""))
        assertTrue(HtmlSanitizer.containsRemoteResources("""<div style="background:url('https://x.test/bg.png')">"""))
        assertFalse(HtmlSanitizer.containsRemoteResources("""<img src="data:image/png;base64,AAAA">"""))
        assertFalse(HtmlSanitizer.containsRemoteResources("""<p style="color:red">Hi <a href="https://x.test/page">link</a></p>"""))
    }

    @Test
    fun `decodeEntities handles named decimal and hex entities once`() {
        assertEquals("a<b>&\"'", HtmlSanitizer.decodeEntities("a&lt;b&gt;&amp;&quot;&apos;"))
        assertEquals("/", HtmlSanitizer.decodeEntities("&#47;"))
        assertEquals("A", HtmlSanitizer.decodeEntities("&#x41;"))
        assertEquals("&#xZZ; &unknown; & plain", HtmlSanitizer.decodeEntities("&#xZZ; &unknown; & plain"))
    }
}
