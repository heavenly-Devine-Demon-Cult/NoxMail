package com.noxmail.presentation.components

import com.noxmail.domain.model.ApiError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class ApiErrorMessagesTest {

    private val zone = ZoneId.of("UTC")
    private val locale = Locale.US
    private val now: Long = ZonedDateTime.of(2026, 12, 30, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    private val allErrors: List<ApiError> = listOf(
        ApiError.MissingApiKey,
        ApiError.InvalidApiKey,
        ApiError.Unauthorized("invalid_csrf"),
        ApiError.Unauthorized(null),
        ApiError.RateLimited(now / 1000L + 3600L),
        ApiError.RateLimited(null),
        ApiError.ExpiredAddress,
        ApiError.NotFound,
        ApiError.NotLoggedIn,
        ApiError.TelegramOwned,
        ApiError.Rejected("domain_not_allowed"),
        ApiError.Rejected(null),
        ApiError.HttpError(502),
        ApiError.MalformedResponse,
        ApiError.Timeout,
        ApiError.Network,
        ApiError.MissingMessageId,
        ApiError.MissingAddress,
    )

    @Test
    fun `every error has a non-empty title and message`() {
        for (error in allErrors) {
            assertTrue("Blank title for $error", apiErrorTitle(error).isNotBlank())
            assertTrue("Blank message for $error", apiErrorMessage(error, now, zone, locale).isNotBlank())
        }
    }

    @Test
    fun `rate limit message includes reset time when known`() {
        val withReset = apiErrorMessage(ApiError.RateLimited(now / 1000L + 3600L), now, zone, locale)
        assertTrue(withReset.contains("4:00 PM"))
        assertTrue(withReset.contains("60 requests per hour"))

        val withoutReset = apiErrorMessage(ApiError.RateLimited(null), now, zone, locale)
        assertFalse(withoutReset.contains("4:00 PM"))
        assertTrue(withoutReset.contains("limit resets"))
    }

    @Test
    fun `invalid key points user to settings`() {
        assertTrue(apiErrorMessage(ApiError.InvalidApiKey).contains("Settings"))
    }

    @Test
    fun `rejected error includes the server code only when present`() {
        assertTrue(apiErrorMessage(ApiError.Rejected("domain_not_allowed")).contains("domain_not_allowed"))
        assertEquals("NoxFake declined the request.", apiErrorMessage(ApiError.Rejected(null)))
    }

    @Test
    fun `http error includes status code`() {
        assertTrue(apiErrorMessage(ApiError.HttpError(503)).contains("503"))
    }

    @Test
    fun `only http and https urls are considered web links`() {
        assertTrue(isHttpUrl("https://example.test/a"))
        assertTrue(isHttpUrl("http://example.test"))
        assertTrue(isHttpUrl("HTTPS://EXAMPLE.TEST"))
        assertFalse(isHttpUrl("javascript:alert(1)"))
        assertFalse(isHttpUrl("file:///etc/passwd"))
        assertFalse(isHttpUrl("content://x"))
        assertFalse(isHttpUrl("mailto:a@b.test"))
        assertFalse(isHttpUrl(""))
        assertFalse(isHttpUrl("ftp://example.test"))
    }
}
