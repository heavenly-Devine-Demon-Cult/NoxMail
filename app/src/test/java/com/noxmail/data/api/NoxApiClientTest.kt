package com.noxmail.data.api

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.RateLimitState
import com.noxmail.testutil.InMemoryRateLimitStore
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Wire-level tests for [NoxApiClient] against MockWebServer: request construction, envelope
 * parsing, error mapping, 429 handling and the shared request budget.
 */
class NoxApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryRateLimitStore
    private lateinit var manager: RateLimitManager
    private lateinit var client: NoxApiClient
    private var nowMillis = 1_700_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemoryRateLimitStore()
        manager = RateLimitManager(store, clock = { nowMillis })
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        client = NoxApiFactory.createClient(
            rateLimitManager = manager,
            baseUrl = server.url("/").toString(),
            client = okHttp,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueueJson(
        body: String,
        code: Int = 200,
        headers: Map<String, String> = emptyMap(),
    ) {
        val response = MockResponse().setResponseCode(code).setBody(body)
        headers.forEach { (name, value) -> response.setHeader(name, value) }
        server.enqueue(response)
    }

    private fun RecordedRequest.formParams(): Map<String, String> {
        val raw = body.readUtf8()
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").associate { pair ->
            val idx = pair.indexOf('=')
            val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            key to value
        }
    }

    private fun assertFailure(result: ApiResult<*>, expected: ApiError) {
        assertTrue("Expected failure $expected but was $result", result is ApiResult.Failure)
        assertEquals(expected, (result as ApiResult.Failure).error)
    }

    // -----------------------------------------------------------------------------------------
    // Request construction
    // -----------------------------------------------------------------------------------------

    @Test
    fun `generate posts form-encoded action with API key header`() = runTest {
        enqueueJson("""{"ok":true,"email":"abc@nox.test","expires_at":1900000000,"session_ttl":3600}""")

        val result = client.generate("tm_secret_key")

        val data = (result as ApiResult.Success).data
        assertEquals("abc@nox.test", data.email)
        assertEquals(1_900_000_000L, data.expiresAtSeconds)
        assertEquals(3600L, data.sessionTtlSeconds)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/index.php", request.path)
        assertEquals("tm_secret_key", request.getHeader("X-API-Key"))
        assertTrue(
            "Expected form encoding, got ${request.getHeader("Content-Type")}",
            request.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"),
        )
        assertEquals(mapOf("action" to "generate"), request.formParams())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `inbox sends action and email fields`() = runTest {
        enqueueJson(
            """{"ok":true,"mails":[{"id":"m1","from":"A <a@b.test>","subject":"Hi","date":1700000000,"read":false}],"expires_at":1900000000,"tg_owned":true}""",
        )

        val result = client.inbox("key-1", "abc@nox.test")

        val page = (result as ApiResult.Success).data
        assertEquals(1, page.messages.size)
        assertEquals("m1", page.messages[0].id)
        assertEquals("A <a@b.test>", page.messages[0].from)
        assertEquals("Hi", page.messages[0].subject)
        assertEquals(1_700_000_000L, page.messages[0].receivedAtSeconds)
        assertEquals(false, page.messages[0].read)
        assertEquals(1_900_000_000L, page.expiresAtSeconds)
        assertEquals(true, page.tgOwned)

        val request = server.takeRequest()
        assertEquals("key-1", request.getHeader("X-API-Key"))
        assertEquals(mapOf("action" to "inbox", "email" to "abc@nox.test"), request.formParams())
    }

    @Test
    fun `read sends email and id and parses full message`() = runTest {
        enqueueJson(
            """{"ok":true,"mail":{"id":"m9","from":"Sender <s@x.test>","subject":"Subj","body":"Plain text","html":"<p>Html</p>","date":1700000100,"read":true}}""",
        )

        val result = client.read("key-1", "abc@nox.test", "m9")

        val detail = (result as ApiResult.Success).data
        assertEquals("m9", detail.id)
        assertEquals("Sender <s@x.test>", detail.from)
        assertEquals("Subj", detail.subject)
        assertEquals("Plain text", detail.bodyText)
        assertEquals("<p>Html</p>", detail.bodyHtml)
        assertEquals(1_700_000_100L, detail.receivedAtSeconds)
        assertTrue(detail.read)

        val request = server.takeRequest()
        assertEquals(
            mapOf("action" to "read", "email" to "abc@nox.test", "id" to "m9"),
            request.formParams(),
        )
    }

    @Test
    fun `read falls back to requested id and true when fields are absent`() = runTest {
        enqueueJson("""{"ok":true,"mail":{"from":"x@y.test","subject":null,"body":"b","html":null,"date":null,"read":null}}""")

        val result = client.read("key-1", "abc@nox.test", "requested-id")

        val detail = (result as ApiResult.Success).data
        assertEquals("requested-id", detail.id)
        assertTrue(detail.read)
    }

    @Test
    fun `extend delete status and stats send documented actions`() = runTest {
        enqueueJson("""{"ok":true,"expires_at":1950000000}""")
        val extended = client.extend("key-1", "abc@nox.test") as ApiResult.Success
        assertEquals(1_950_000_000L, extended.data.expiresAtSeconds)
        assertEquals(
            mapOf("action" to "extend", "email" to "abc@nox.test"),
            server.takeRequest().formParams(),
        )

        enqueueJson("""{"ok":true}""")
        assertTrue(client.delete("key-1", "abc@nox.test") is ApiResult.Success)
        assertEquals(
            mapOf("action" to "delete", "email" to "abc@nox.test"),
            server.takeRequest().formParams(),
        )

        enqueueJson(
            """{"ok":true,"loggedIn":true,"email":"abc@nox.test","expires_at":1950000000,"expired":false,"telegram_id":null,"tg_owned":true,"session_ttl":1800}""",
        )
        val status = (client.status("key-1", "abc@nox.test") as ApiResult.Success).data
        assertTrue(status.loggedIn)
        assertEquals("abc@nox.test", status.email)
        assertEquals(1_950_000_000L, status.expiresAtSeconds)
        assertTrue(status.tgOwned)
        assertEquals(1800L, status.sessionTtlSeconds)
        assertEquals(
            mapOf("action" to "status", "email" to "abc@nox.test"),
            server.takeRequest().formParams(),
        )

        enqueueJson("""{"ok":true,"total":100,"active":20,"expired":80}""")
        val stats = (client.validateKey("key-2") as ApiResult.Success).data
        assertEquals(100L, stats.total)
        assertEquals(20L, stats.active)
        assertEquals(80L, stats.expired)
        val statsRequest = server.takeRequest()
        assertEquals("key-2", statsRequest.getHeader("X-API-Key"))
        assertEquals(mapOf("action" to "stats"), statsRequest.formParams())
    }

    // -----------------------------------------------------------------------------------------
    // Error mapping
    // -----------------------------------------------------------------------------------------

    @Test
    fun `ok false messages map to typed errors`() = runTest {
        enqueueJson("""{"ok":false,"msg":"expired"}""")
        assertFailure(client.inbox("key-1", "a@b.test"), ApiError.ExpiredAddress)

        enqueueJson("""{"ok":false,"msg":"Not found"}""")
        assertFailure(client.read("key-1", "a@b.test", "m1"), ApiError.NotFound)

        enqueueJson("""{"ok":false,"msg":"Not logged in"}""")
        assertFailure(client.status("key-1", "a@b.test"), ApiError.NotLoggedIn)

        enqueueJson("""{"ok":false,"msg":"telegram_owned"}""")
        assertFailure(client.extend("key-1", "a@b.test"), ApiError.TelegramOwned)

        enqueueJson("""{"ok":false,"msg":"already_owned"}""")
        assertFailure(client.generate("key-1"), ApiError.Rejected("already_owned"))

        enqueueJson("""{"ok":false,"msg":"invalid_api_key"}""")
        assertFailure(client.generate("key-1"), ApiError.InvalidApiKey)
    }

    @Test
    fun `status expired envelope maps to ExpiredAddress`() = runTest {
        enqueueJson("""{"ok":false,"loggedIn":false,"reason":"expired"}""")
        assertFailure(client.status("key-1", "a@b.test"), ApiError.ExpiredAddress)
    }

    @Test
    fun `status with ok true but loggedIn false and expired maps to ExpiredAddress`() = runTest {
        enqueueJson("""{"ok":true,"loggedIn":false,"expired":true,"reason":"expired"}""")
        assertFailure(client.status("key-1", "a@b.test"), ApiError.ExpiredAddress)
    }

    @Test
    fun `http 401 maps to InvalidApiKey`() = runTest {
        enqueueJson("""{"ok":false,"msg":"invalid_api_key"}""", code = 401)
        assertFailure(client.validateKey("bad-key"), ApiError.InvalidApiKey)
    }

    @Test
    fun `http 403 maps to Unauthorized with code`() = runTest {
        enqueueJson("""{"ok":false,"msg":"invalid_csrf"}""", code = 403)
        assertFailure(client.generate("key-1"), ApiError.Unauthorized("invalid_csrf"))
    }

    @Test
    fun `http 500 maps to HttpError`() = runTest {
        enqueueJson("""{"ok":false,"msg":"boom"}""", code = 500)
        assertFailure(client.generate("key-1"), ApiError.HttpError(500))
    }

    @Test
    fun `malformed json maps to MalformedResponse`() = runTest {
        enqueueJson("<html>not json</html>")
        assertFailure(client.generate("key-1"), ApiError.MalformedResponse)
    }

    @Test
    fun `json without ok boolean maps to MalformedResponse`() = runTest {
        enqueueJson("""{"email":"a@b.test"}""")
        assertFailure(client.generate("key-1"), ApiError.MalformedResponse)
    }

    @Test
    fun `generate without email maps to MalformedResponse`() = runTest {
        enqueueJson("""{"ok":true}""")
        assertFailure(client.generate("key-1"), ApiError.MalformedResponse)
    }

    @Test
    fun `read without mail object maps to MalformedResponse`() = runTest {
        enqueueJson("""{"ok":true}""")
        assertFailure(client.read("key-1", "a@b.test", "m1"), ApiError.MalformedResponse)
    }

    @Test
    fun `blank key short-circuits without network or budget use`() = runTest {
        val result = client.generate("   ")
        assertFailure(result, ApiError.MissingApiKey)
        assertEquals(0, server.requestCount)
        assertEquals(RateLimitState.Unknown, manager.state.value)
    }

    @Test
    fun `blank email or id short-circuits without network`() = runTest {
        assertFailure(client.inbox("key-1", " "), ApiError.MissingAddress)
        assertFailure(client.read("key-1", "a@b.test", " "), ApiError.MissingMessageId)
        assertFailure(client.read("key-1", " ", "m1"), ApiError.MissingAddress)
        assertFailure(client.extend("key-1", ""), ApiError.MissingAddress)
        assertFailure(client.delete("key-1", ""), ApiError.MissingAddress)
        assertFailure(client.status("key-1", ""), ApiError.MissingAddress)
        assertEquals(0, server.requestCount)
    }

    // -----------------------------------------------------------------------------------------
    // Rate limiting
    // -----------------------------------------------------------------------------------------

    @Test
    fun `rate limit headers update shared budget`() = runTest {
        val reset = nowMillis / 1000L + 1800L
        enqueueJson(
            """{"ok":true,"email":"a@b.test","expires_at":1900000000}""",
            headers = mapOf(
                "X-RateLimit-Limit" to "60",
                "X-RateLimit-Remaining" to "42",
                "X-RateLimit-Reset" to reset.toString(),
            ),
        )

        client.generate("key-1")

        val state = manager.state.value
        assertEquals(60, state.limit)
        assertEquals(42, state.remaining)
        assertEquals(reset, state.resetAtEpochSeconds)
        assertEquals(nowMillis, state.updatedAtMillis)
        assertEquals(state, store.stored)
    }

    @Test
    fun `http 429 returns RateLimited with body reset time and blocks further calls`() = runTest {
        val reset = nowMillis / 1000L + 900L
        enqueueJson("""{"ok":false,"msg":"rate_limited","reset_at":$reset}""", code = 429)

        val first = client.generate("key-1")
        assertFailure(first, ApiError.RateLimited(reset))

        val state = manager.state.value
        assertEquals(0, state.remaining)
        assertEquals(reset, state.resetAtEpochSeconds)
        assertTrue(state.isBlockedAt(nowMillis))

        // No retry, no second network call: the budget manager refuses before the wire.
        val second = client.generate("key-1")
        assertFailure(second, ApiError.RateLimited(reset))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `http 429 falls back to header reset when body has none`() = runTest {
        val reset = nowMillis / 1000L + 600L
        enqueueJson(
            """{"ok":false}""",
            code = 429,
            headers = mapOf("X-RateLimit-Reset" to reset.toString()),
        )

        assertFailure(client.generate("key-1"), ApiError.RateLimited(reset))
        assertEquals(reset, manager.state.value.resetAtEpochSeconds)
    }

    @Test
    fun `locally exhausted budget prevents the request from being sent`() = runTest {
        val resetSeconds = nowMillis / 1000L + 300L
        store.stored = RateLimitState(
            limit = 60,
            remaining = 0,
            resetAtEpochSeconds = resetSeconds,
            updatedAtMillis = nowMillis,
        )
        val exhausted = RateLimitManager(store, clock = { nowMillis })
        client = NoxApiFactory.createClient(
            rateLimitManager = exhausted,
            baseUrl = server.url("/").toString(),
            client = OkHttpClient(),
        )

        assertFailure(client.inbox("key-1", "a@b.test"), ApiError.RateLimited(resetSeconds))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `budget reopens after the reset moment`() = runTest {
        val resetSeconds = nowMillis / 1000L + 60L
        store.stored = RateLimitState(
            limit = 60,
            remaining = 0,
            resetAtEpochSeconds = resetSeconds,
            updatedAtMillis = nowMillis,
        )
        val reloaded = RateLimitManager(store, clock = { nowMillis })
        client = NoxApiFactory.createClient(
            rateLimitManager = reloaded,
            baseUrl = server.url("/").toString(),
            client = OkHttpClient(),
        )
        enqueueJson("""{"ok":true,"email":"a@b.test"}""")

        nowMillis += 61_000L
        val result = client.generate("key-1")

        assertNotNull((result as? ApiResult.Success)?.data)
        assertEquals(1, server.requestCount)
        assertEquals(59, reloaded.state.value.remaining)
    }
}
