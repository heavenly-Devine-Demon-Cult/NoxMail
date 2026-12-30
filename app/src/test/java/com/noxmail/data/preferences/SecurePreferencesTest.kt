package com.noxmail.data.preferences

import com.noxmail.testutil.FakeCipher
import com.noxmail.testutil.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurePreferencesTest {

    private val store = InMemoryKeyValueStore()
    private val cipher = FakeCipher()

    @Test
    fun `key is stored encrypted and can be read back`() {
        val prefs = SecurePreferences(store, cipher)

        prefs.saveApiKey("  tm_live_secret_123  ")

        assertEquals("tm_live_secret_123", prefs.getApiKey())
        assertTrue(prefs.hasApiKey())
        val stored = store.values.values.single()
        assertNotEquals("tm_live_secret_123", stored)
        assertTrue(stored.startsWith(FakeCipher.PREFIX))
        assertFalse(store.values.keys.any { it.contains("secret") })
    }

    @Test
    fun `new instance decrypts the same stored key`() {
        SecurePreferences(store, cipher).saveApiKey("tm_live_secret_123")

        val reopened = SecurePreferences(store, cipher)

        assertEquals("tm_live_secret_123", reopened.getApiKey())
        assertTrue(reopened.hasApiKey())
    }

    @Test
    fun `undecryptable value is dropped instead of failing forever`() {
        store.putString("api_key_encrypted", "garbage")
        cipher.failDecrypt = true
        val prefs = SecurePreferences(store, cipher)

        assertNull(prefs.getApiKey())
        assertFalse(prefs.hasApiKey())
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun `clearApiKey removes stored value`() {
        val prefs = SecurePreferences(store, cipher)
        prefs.saveApiKey("tm_live_secret_123")

        prefs.clearApiKey()

        assertNull(prefs.getApiKey())
        assertFalse(prefs.hasApiKey())
        assertTrue(store.values.isEmpty())
        // Even a fresh instance sees no key.
        assertNull(SecurePreferences(store, cipher).getApiKey())
    }

    @Test
    fun `saving a new key replaces the previous one`() {
        val prefs = SecurePreferences(store, cipher)
        prefs.saveApiKey("first-key")
        prefs.saveApiKey("second-key")

        assertEquals("second-key", prefs.getApiKey())
        assertEquals(1, store.values.size)
        assertEquals("second-key", SecurePreferences(store, cipher).getApiKey())
    }

    @Test
    fun `blank saved key is not treated as existing`() {
        store.putString("api_key_encrypted", cipher.encrypt("   "))
        val prefs = SecurePreferences(store, cipher)
        assertNull(prefs.getApiKey())
    }
}
