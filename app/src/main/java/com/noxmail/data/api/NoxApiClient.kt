package com.noxmail.data.api

import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.GeneratedAddress
import com.noxmail.domain.model.InboxPage
import com.noxmail.domain.model.ServiceStats
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull
import okhttp3.ConnectionSpec
import okhttp3.Headers
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/** Documented NoxFake endpoint root. All actions are POSTed to `api/index.php` below it. */
const val NOXFAKE_BASE_URL = "https://noxfake.com/"

/** Builds the HTTPS-only Retrofit stack used to talk to NoxFake. */
object NoxApiFactory {

    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        // No hidden retries: every request that is sent must be counted against the hourly budget.
        .retryOnConnectionFailure(false)
        // Following a redirect could re-send a POST and silently consume another request.
        .followRedirects(false)
        .followSslRedirects(false)
        // HTTPS only, modern TLS versions and cipher suites.
        .connectionSpecs(listOf(ConnectionSpec.RESTRICTED_TLS))
        .build()

    fun createService(
        baseUrl: String = NOXFAKE_BASE_URL,
        client: OkHttpClient = okHttpClient(),
    ): NoxApiService = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .build()
        .create(NoxApiService::class.java)

    fun createClient(
        rateLimitManager: RateLimitManager,
        baseUrl: String = NOXFAKE_BASE_URL,
        client: OkHttpClient = okHttpClient(),
    ): NoxApiClient = NoxApiClient(createService(baseUrl, client), rateLimitManager)
}

/**
 * NoxFake API client.
 *
 * Responsibilities:
 *  - builds form-encoded POSTs with the `X-API-Key` header (via [NoxApiService]);
 *  - checks the documented `ok` field instead of trusting the HTTP status;
 *  - maps every documented error (`invalid_api_key`, `expired`, `Not found`, `Not logged in`,
 *    `telegram_owned`, HTTP 429, ...) to a typed [ApiError];
 *  - feeds every exchange through the shared [RateLimitManager].
 *
 * The API key is never logged. No logging interceptor is installed.
 */
class NoxApiClient(
    private val service: NoxApiService,
    private val rateLimitManager: RateLimitManager,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : NoxApi {

    override suspend fun validateKey(apiKey: String): ApiResult<ServiceStats> =
        execute(apiKey, ApiAction.STATS) { obj ->
            ApiResult.Success(json.decodeFromJsonElement<StatsResponse>(obj).toDomain())
        }

    override suspend fun generate(apiKey: String): ApiResult<GeneratedAddress> =
        execute(apiKey, ApiAction.GENERATE) { obj ->
            val dto = json.decodeFromJsonElement<GenerateResponse>(obj)
            val email = dto.email?.trim().orEmpty()
            if (email.isEmpty()) {
                ApiResult.Failure(ApiError.MalformedResponse)
            } else {
                ApiResult.Success(
                    GeneratedAddress(
                        email = email,
                        expiresAtSeconds = dto.expiresAt,
                        sessionTtlSeconds = dto.sessionTtl,
                    ),
                )
            }
        }

    override suspend fun inbox(apiKey: String, email: String): ApiResult<InboxPage> {
        if (email.isBlank()) return ApiResult.Failure(ApiError.MissingAddress)
        return execute(apiKey, ApiAction.INBOX, mapOf("email" to email)) { obj ->
            ApiResult.Success(json.decodeFromJsonElement<InboxResponse>(obj).toDomain())
        }
    }

    override suspend fun read(apiKey: String, email: String, id: String): ApiResult<EmailDetail> {
        if (email.isBlank()) return ApiResult.Failure(ApiError.MissingAddress)
        if (id.isBlank()) return ApiResult.Failure(ApiError.MissingMessageId)
        return execute(apiKey, ApiAction.READ, mapOf("email" to email, "id" to id)) { obj ->
            val dto = json.decodeFromJsonElement<ReadResponse>(obj)
            val mail = dto.mail ?: return@execute ApiResult.Failure(ApiError.MalformedResponse)
            ApiResult.Success(mail.toDomain(requestedId = id))
        }
    }

    override suspend fun extend(apiKey: String, email: String): ApiResult<ExtendedExpiry> {
        if (email.isBlank()) return ApiResult.Failure(ApiError.MissingAddress)
        return execute(apiKey, ApiAction.EXTEND, mapOf("email" to email)) { obj ->
            val dto = json.decodeFromJsonElement<ExtendResponse>(obj)
            ApiResult.Success(ExtendedExpiry(expiresAtSeconds = dto.expiresAt))
        }
    }

    override suspend fun delete(apiKey: String, email: String): ApiResult<Unit> {
        if (email.isBlank()) return ApiResult.Failure(ApiError.MissingAddress)
        return execute(apiKey, ApiAction.DELETE, mapOf("email" to email)) {
            ApiResult.Success(Unit)
        }
    }

    override suspend fun status(apiKey: String, email: String): ApiResult<AddressStatus> {
        if (email.isBlank()) return ApiResult.Failure(ApiError.MissingAddress)
        return execute(apiKey, ApiAction.STATUS, mapOf("email" to email)) { obj ->
            val status = json.decodeFromJsonElement<StatusResponse>(obj).toDomain(requestedEmail = email)
            if (status.expired && !status.loggedIn) {
                ApiResult.Failure(ApiError.ExpiredAddress)
            } else {
                ApiResult.Success(status)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Transport
    // -----------------------------------------------------------------------------------------

    private sealed interface Transport {
        data class Response(
            val code: Int,
            val payload: String?,
            val headers: RateLimitHeaders,
            val bodyResetAtSeconds: Long?,
        ) : Transport

        data class Failure(val error: ApiError) : Transport
    }

    private sealed interface Envelope {
        data class Ok(val obj: JsonObject) : Envelope
        data class Error(val error: ApiError) : Envelope
    }

    private suspend fun <T> execute(
        apiKey: String,
        action: String,
        params: Map<String, String> = emptyMap(),
        parse: (JsonObject) -> ApiResult<T>,
    ): ApiResult<T> {
        return when (val transport = post(apiKey, action, params)) {
            is Transport.Failure -> ApiResult.Failure(transport.error)
            is Transport.Response -> when (val envelope = parseEnvelope(transport)) {
                is Envelope.Error -> ApiResult.Failure(envelope.error)
                is Envelope.Ok -> try {
                    parse(envelope.obj)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SerializationException) {
                    ApiResult.Failure(ApiError.MalformedResponse)
                } catch (e: IllegalArgumentException) {
                    ApiResult.Failure(ApiError.MalformedResponse)
                }
            }
        }
    }

    private suspend fun post(apiKey: String, action: String, params: Map<String, String>): Transport {
        val key = apiKey.trim()
        if (key.isEmpty()) return Transport.Failure(ApiError.MissingApiKey)

        try {
            // Reserve from the shared hourly budget before touching the network.
            rateLimitManager.acquire()
        } catch (e: RateLimitManager.ExhaustedException) {
            return Transport.Failure(ApiError.RateLimited(e.resetAtEpochSeconds))
        }

        return try {
            val response = service.post(apiKey = key, action = action, params = params)
            val headers = response.headers().toRateLimitHeaders()
            val payload = (if (response.isSuccessful) response.body() else response.errorBody())
                ?.use { it.string() }
            val bodyResetAt = parseResetAt(payload)
            rateLimitManager.onResponse(
                httpCode = response.code(),
                limitHeader = headers.limit,
                remainingHeader = headers.remaining,
                resetHeaderSeconds = headers.resetAtEpochSeconds,
                bodyResetAtSeconds = if (response.code() == 429) bodyResetAt else null,
            )
            Transport.Response(
                code = response.code(),
                payload = payload,
                headers = headers,
                bodyResetAtSeconds = bodyResetAt,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedIOException) {
            // SocketTimeoutException, connect/read/write timeouts and OkHttp's call timeout.
            Transport.Failure(ApiError.Timeout)
        } catch (e: IOException) {
            Transport.Failure(ApiError.Network)
        }
    }

    private fun parseEnvelope(transport: Transport.Response): Envelope {
        val payload = transport.payload
        val obj: JsonObject? = if (payload.isNullOrBlank()) {
            null
        } else {
            runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
        }
        val msg = obj?.get("msg").asStringOrNull()
        val reason = obj?.get("reason").asStringOrNull()

        // Status codes that carry meaning beyond the JSON body (per the NoxFake docs).
        when (transport.code) {
            429 -> return Envelope.Error(
                ApiError.RateLimited(transport.bodyResetAtSeconds ?: transport.headers.resetAtEpochSeconds),
            )
            401 -> return Envelope.Error(ApiError.InvalidApiKey)
            403 -> return Envelope.Error(ApiError.Unauthorized(msg))
        }
        if (transport.code !in 200..299) {
            return Envelope.Error(ApiError.HttpError(transport.code))
        }

        if (obj == null) return Envelope.Error(ApiError.MalformedResponse)
        val ok = obj.booleanOrNull("ok") ?: return Envelope.Error(ApiError.MalformedResponse)

        if (!ok) {
            val error = when {
                msg == "invalid_api_key" -> ApiError.InvalidApiKey
                msg == "expired" || reason == "expired" -> ApiError.ExpiredAddress
                msg == "Not found" -> ApiError.NotFound
                msg == "Not logged in" -> ApiError.NotLoggedIn
                msg == "telegram_owned" -> ApiError.TelegramOwned
                else -> ApiError.Rejected(msg)
            }
            return Envelope.Error(error)
        }
        return Envelope.Ok(obj)
    }

    private fun parseResetAt(payload: String?): Long? {
        if (payload.isNullOrBlank()) return null
        val obj = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return null
        return obj["reset_at"].asEpochSecondsOrNull()
    }

    private fun Headers.toRateLimitHeaders(): RateLimitHeaders = RateLimitHeaders(
        limit = get("X-RateLimit-Limit")?.trim()?.toIntOrNull(),
        remaining = get("X-RateLimit-Remaining")?.trim()?.toIntOrNull(),
        resetAtEpochSeconds = get("X-RateLimit-Reset")?.trim()?.toLongOrNull(),
    )
}

private fun JsonObject.booleanOrNull(key: String): Boolean? {
    val primitive = get(key) as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.booleanOrNull
}

private fun JsonElement?.asStringOrNull(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    return primitive.content
}

private fun JsonElement?.asEpochSecondsOrNull(): Long? {
    val primitive = this as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content.trim().toLongOrNull() else primitive.longOrNull
}
