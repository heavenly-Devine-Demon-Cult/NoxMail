package com.noxmail.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {

    @Test
    fun `tab routes are exactly inbox addresses history settings`() {
        assertEquals(listOf("inbox", "addresses", "history", "settings"), Routes.TAB_ROUTES)
        assertTrue(Routes.TAB_ROUTES.all { Routes.isTab(it) })
    }

    @Test
    fun `onboarding and reader never show the bottom bar`() {
        assertFalse(shouldShowBottomBar(Routes.ONBOARDING))
        assertFalse(shouldShowBottomBar(Routes.reader("box@nox.test", "m1")))
        assertFalse(shouldShowBottomBar(null))
        assertTrue(shouldShowBottomBar(Routes.INBOX))
        assertTrue(shouldShowBottomBar(Routes.ADDRESSES))
        assertTrue(shouldShowBottomBar(Routes.HISTORY))
        assertTrue(shouldShowBottomBar(Routes.SETTINGS))
    }

    @Test
    fun `reader route round trips arbitrary emails and message ids`() {
        val cases = listOf(
            "box@nox.test" to "m1",
            "a+b/c=d e@nox.test" to "id/with/slashes and spaces",
            "unicode-ünïcode@example.test" to "msg-123_abc.def",
            "x@y.test" to "a?b#c&d=e%20f",
            "plain" to "ok",
        )
        for ((email, messageId) in cases) {
            val route = Routes.reader(email, messageId)
            val segments = route.split("/")
            assertEquals("reader route has three path segments: $route", 3, segments.size)
            assertEquals(Routes.TAB_ROUTES.none { route == it }, true)
            assertFalse(Routes.isTab(route))
            val encodedEmail = segments[1]
            val encodedId = segments[2]
            // Encoded arguments contain no reserved characters and no whitespace.
            for (segment in listOf(encodedEmail, encodedId)) {
                assertTrue("Unexpected character in $segment", segment.all { it.isLetterOrDigit() || it == '-' || it == '_' })
            }
            assertEquals(email, Routes.decodeArgument(encodedEmail))
            assertEquals(messageId, Routes.decodeArgument(encodedId))
        }
    }

    @Test
    fun `reader route never contains raw slashes from arguments`() {
        val route = Routes.reader("a/b@c.test", "m/1/2")
        assertEquals(3, route.split("/").size)
    }

    @Test
    fun `invalid encoded arguments decode to null`() {
        assertNull(Routes.decodeArgument(null))
        assertNull(Routes.decodeArgument(""))
        assertNull(Routes.decodeArgument("!!!not-base64!!!"))
    }
}
