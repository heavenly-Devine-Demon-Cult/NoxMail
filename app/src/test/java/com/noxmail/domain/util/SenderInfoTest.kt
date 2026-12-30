package com.noxmail.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SenderInfoTest {

    @Test
    fun `parses display name and angle address`() {
        val sender = parseSender("Acme Support <support@acme.test>")
        assertEquals("Acme Support", sender.displayName)
        assertEquals("support@acme.test", sender.emailAddress)
        assertEquals("A", sender.initial)
        assertTrue(sender.showsAddressLine)
    }

    @Test
    fun `strips quotes around display name`() {
        val sender = parseSender("\"Doe, Jane\" <jane@example.test>")
        assertEquals("Doe, Jane", sender.displayName)
        assertEquals("jane@example.test", sender.emailAddress)
        assertEquals("D", sender.initial)
    }

    @Test
    fun `missing display name falls back to address`() {
        val sender = parseSender("<only@example.test>")
        assertEquals("only@example.test", sender.displayName)
        assertEquals("only@example.test", sender.emailAddress)
        assertFalse(sender.showsAddressLine)
    }

    @Test
    fun `plain email shows address as name and hides duplicate address line`() {
        val sender = parseSender("plain@example.test")
        assertEquals("plain@example.test", sender.displayName)
        assertEquals("plain@example.test", sender.emailAddress)
        assertFalse(sender.showsAddressLine)
    }

    @Test
    fun `name without address has no address line`() {
        val sender = parseSender("mailer-daemon")
        assertEquals("mailer-daemon", sender.displayName)
        assertNull(sender.emailAddress)
        assertEquals("M", sender.initial)
        assertFalse(sender.showsAddressLine)
    }

    @Test
    fun `blank sender is labelled unknown without inventing an address`() {
        val sender = parseSender("   ")
        assertEquals("Unknown sender", sender.displayName)
        assertNull(sender.emailAddress)
        assertEquals("U", sender.initial)
        assertFalse(sender.showsAddressLine)
        assertEquals("Unknown sender", parseSender(null).displayName)
    }

    @Test
    fun `initial is uppercased unicode letter`() {
        assertEquals("É", parseSender("émile <e@x.test>").initial)
    }
}
