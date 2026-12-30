package com.noxmail.domain.html

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailHtmlDocumentTest {

    @Test
    fun `blocked document disables scripts frames and remote images`() {
        val doc = EmailHtmlDocument.build("<p>Hello</p>", allowRemoteImages = false)

        assertTrue(doc.startsWith("<!DOCTYPE html>"))
        assertTrue(doc.contains("<meta charset=\"utf-8\">"))
        assertTrue(doc.contains("Content-Security-Policy"))
        assertTrue(doc.contains("default-src 'none'"))
        assertTrue(doc.contains("script-src 'none'"))
        assertTrue(doc.contains("frame-src 'none'"))
        assertTrue(doc.contains("object-src 'none'"))
        assertTrue(doc.contains("form-action 'none'"))
        assertTrue(doc.contains("base-uri 'none'"))
        assertTrue(doc.contains("connect-src 'none'"))
        assertTrue(doc.contains("img-src data:;"))
        assertFalse(doc.contains("img-src https:"))
        assertTrue(doc.contains("<p>Hello</p>"))
        assertTrue(doc.endsWith("</body></html>"))
    }

    @Test
    fun `allowed document permits only http https and data images`() {
        val doc = EmailHtmlDocument.build("<p>Hello</p>", allowRemoteImages = true)

        assertTrue(doc.contains("img-src https: http: data:;"))
        assertTrue(doc.contains("script-src 'none'"))
        assertTrue(doc.contains("default-src 'none'"))
    }

    @Test
    fun `base styles preserve typography and palette`() {
        val doc = EmailHtmlDocument.build("", allowRemoteImages = false)
        assertTrue(doc.contains("#171916"))
        assertTrue(doc.contains("#C66B4E"))
        assertTrue(doc.contains("overflow-wrap: anywhere"))
        assertTrue(doc.contains("img { max-width: 100% !important; height: auto !important; }"))
    }
}
