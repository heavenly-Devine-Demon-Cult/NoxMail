package com.noxmail.data.repository

import com.noxmail.data.api.NoxApi
import com.noxmail.data.api.RateLimitManager
import com.noxmail.data.database.AddressDao
import com.noxmail.data.database.AddressEntity
import com.noxmail.data.preferences.SecurePreferences
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.InboxSnapshot
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.TempAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single source of truth for addresses, inbox data and API-backed operations.
 *
 * Local persistence (Room + encrypted preferences) is the source for address records; NoxFake is
 * the source for messages, expiry and status. Nothing is fabricated: every state-changing call
 * returns the real [ApiResult] from the API, and cached inbox messages only ever come from a
 * successful `inbox` response.
 */
class EmailRepository(
    private val api: NoxApi,
    private val addressDao: AddressDao,
    private val securePreferences: SecurePreferences,
    private val userPreferences: UserPreferences,
    private val rateLimitManager: RateLimitManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** In-memory inbox cache for the current app process, keyed by address. */
    private val _inboxCache = MutableStateFlow<Map<String, InboxSnapshot>>(emptyMap())
    val inboxCache: StateFlow<Map<String, InboxSnapshot>> = _inboxCache.asStateFlow()

    val allAddresses: Flow<List<TempAddress>> = addressDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    val activeAddresses: Flow<List<TempAddress>> = addressDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    val selectedEmail: StateFlow<String?> = userPreferences.selectedEmail

    val autoRefreshMinutes: StateFlow<Int> = userPreferences.autoRefreshMinutes

    val refreshOnOpen: StateFlow<Boolean> = userPreferences.refreshOnOpen

    val rateLimit: StateFlow<RateLimitState> = rateLimitManager.state

    val selectedAddress: Flow<TempAddress?> = combine(selectedEmail, allAddresses) { email, addresses ->
        email?.let { selected -> addresses.firstOrNull { it.email == selected } }
    }

    /** Serialises inbox refreshes so two screens (or a double tap) can never send the same fetch twice. */
    private val inboxMutex = Mutex()

    fun hasApiKey(): Boolean = securePreferences.hasApiKey()

    fun currentApiKey(): String? = securePreferences.getApiKey()

    // -----------------------------------------------------------------------------------------
    // Refresh preferences
    // -----------------------------------------------------------------------------------------

    /** Sets the automatic refresh interval in minutes while Inbox is open. `0` disables it. */
    fun setAutoRefreshMinutes(minutes: Int) {
        userPreferences.setAutoRefreshMinutes(minutes)
    }

    /** Whether opening the Inbox tab fetches the latest messages. Manual refresh is always available. */
    fun setRefreshOnOpen(enabled: Boolean) {
        userPreferences.setRefreshOnOpen(enabled)
    }

    // -----------------------------------------------------------------------------------------
    // API key lifecycle
    // -----------------------------------------------------------------------------------------

    /**
     * Validates [input] with the side-effect-free, documented `stats` action, then stores it
     * encrypted. If the key differs from the previously stored one, locally saved addresses and
     * cached messages (which belonged to the old key) are cleared as well.
     */
    suspend fun validateAndSaveApiKey(input: String): ApiResult<Unit> = withContext(ioDispatcher) {
        val key = input.trim()
        if (key.isEmpty()) return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        val previousKey = securePreferences.getApiKey()

        when (val result = api.validateKey(key)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                securePreferences.saveApiKey(key)
                if (previousKey != key) {
                    // Addresses, cached messages and the budget snapshot all belonged to the old key.
                    clearLocalDataInternal()
                    rateLimitManager.reset()
                }
                ApiResult.Success(Unit)
            }
        }
    }

    /**
     * Removes the stored API key and everything that belongs to it on this device: addresses,
     * history, cached messages, selection and the request-budget snapshot. Nothing is deleted on
     * NoxFake's servers.
     */
    suspend fun removeApiKey() = withContext(ioDispatcher) {
        clearLocalDataInternal()
        rateLimitManager.reset()
        securePreferences.clearApiKey()
        Unit
    }

    // -----------------------------------------------------------------------------------------
    // Addresses
    // -----------------------------------------------------------------------------------------

    /** Calls `generate` and stores the returned address as active + selected. */
    suspend fun generateAddress(): ApiResult<TempAddress> = withContext(ioDispatcher) {
        val key = requireKey() ?: return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        when (val result = api.generate(key)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val generated = result.data
                val now = clock()
                val existing = addressDao.getByEmail(generated.email)
                val entity = AddressEntity(
                    email = generated.email,
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    expiresAtSeconds = generated.expiresAtSeconds ?: existing?.expiresAtSeconds,
                    sessionTtlSeconds = generated.sessionTtlSeconds ?: existing?.sessionTtlSeconds,
                    isActive = true,
                    apiExpired = false,
                    tgOwned = existing?.tgOwned ?: false,
                    lastCheckedAtMillis = now,
                    lastSelectedAtMillis = now,
                )
                addressDao.upsert(entity)
                userPreferences.setSelectedEmail(entity.email)
                ApiResult.Success(entity.toDomain())
            }
        }
    }

    /** Makes [email] the current address and keeps it in the Addresses workspace. */
    suspend fun selectAddress(email: String): Boolean = withContext(ioDispatcher) {
        val existing = addressDao.getByEmail(email) ?: return@withContext false
        val updated = existing.copy(isActive = true, lastSelectedAtMillis = clock())
        addressDao.upsert(updated)
        userPreferences.setSelectedEmail(email)
        true
    }

    /**
     * Local-only: hides [email] from the Addresses workspace while keeping it in History.
     * If it was selected, the most recently used remaining active address becomes selected.
     */
    suspend fun removeFromAddresses(email: String) = withContext(ioDispatcher) {
        val existing = addressDao.getByEmail(email) ?: return@withContext
        if (existing.isActive) {
            addressDao.upsert(existing.copy(isActive = false))
        }
        if (userPreferences.selectedEmail.value == email) {
            userPreferences.setSelectedEmail(addressDao.getActive().firstOrNull()?.email)
        }
    }

    /**
     * Local-only: removes a single address record and its cached inbox from this device.
     * Nothing is deleted on NoxFake. This is also how an inactive History entry is forgotten.
     */
    suspend fun removeLocalRecord(email: String) = withContext(ioDispatcher) {
        addressDao.deleteByEmail(email)
        _inboxCache.update { it - email }
        if (userPreferences.selectedEmail.value == email) {
            userPreferences.setSelectedEmail(addressDao.getActive().firstOrNull()?.email)
        }
    }

    /**
     * Local-only: clears every address, the cached inboxes and the selection on this device.
     * NoxFake addresses and messages are untouched, and the API key stays stored.
     */
    suspend fun clearLocalHistory() = withContext(ioDispatcher) {
        clearLocalDataInternal()
    }

    /**
     * Remote + local: calls `delete` on NoxFake (permanently removing the address and its
     * messages) and only removes the local record when the API confirms `ok: true`.
     */
    suspend fun deleteAddressRemotely(email: String): ApiResult<Unit> = withContext(ioDispatcher) {
        val key = requireKey() ?: return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        when (val result = api.delete(key, email)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                addressDao.deleteByEmail(email)
                _inboxCache.update { it - email }
                if (userPreferences.selectedEmail.value == email) {
                    userPreferences.setSelectedEmail(addressDao.getActive().firstOrNull()?.email)
                }
                ApiResult.Success(Unit)
            }
        }
    }

    /** Calls `extend` and stores the expiry NoxFake returns. */
    suspend fun extendAddress(email: String): ApiResult<ExtendedExpiry> = withContext(ioDispatcher) {
        val key = requireKey() ?: return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        when (val result = api.extend(key, email)) {
            is ApiResult.Failure -> {
                if (result.error == ApiError.ExpiredAddress) markExpired(email)
                result
            }

            is ApiResult.Success -> {
                val newExpiry = result.data.expiresAtSeconds
                val now = clock()
                addressDao.getByEmail(email)?.let { entity ->
                    addressDao.upsert(
                        entity.copy(
                            expiresAtSeconds = newExpiry ?: entity.expiresAtSeconds,
                            apiExpired = false,
                            lastCheckedAtMillis = now,
                        ),
                    )
                }
                _inboxCache.update { cache ->
                    val snapshot = cache[email] ?: return@update cache
                    cache + (email to snapshot.copy(expiresAtSeconds = newExpiry ?: snapshot.expiresAtSeconds))
                }
                result
            }
        }
    }

    /** Calls `status` and updates the stored expiry/expired/Telegram-ownership facts. */
    suspend fun checkAddressStatus(email: String): ApiResult<AddressStatus> = withContext(ioDispatcher) {
        val key = requireKey() ?: return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        when (val result = api.status(key, email)) {
            is ApiResult.Failure -> {
                if (result.error == ApiError.ExpiredAddress) markExpired(email)
                result
            }

            is ApiResult.Success -> {
                val status = result.data
                val active = status.loggedIn && !status.expired
                val now = clock()
                addressDao.getByEmail(email)?.let { entity ->
                    addressDao.upsert(
                        entity.copy(
                            expiresAtSeconds = status.expiresAtSeconds ?: entity.expiresAtSeconds,
                            sessionTtlSeconds = status.sessionTtlSeconds ?: entity.sessionTtlSeconds,
                            tgOwned = status.tgOwned,
                            apiExpired = !active,
                            lastCheckedAtMillis = now,
                        ),
                    )
                }
                if (active) result else ApiResult.Failure(ApiError.ExpiredAddress)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Inbox and messages
    // -----------------------------------------------------------------------------------------

    /**
     * Calls `inbox` for [email]. Locally expired addresses are rejected without spending a
     * request. On success the in-memory inbox cache and stored expiry facts are updated.
     */
    suspend fun refreshInbox(email: String): ApiResult<InboxSnapshot> = withContext(ioDispatcher) {
        inboxMutex.withLock {
            val key = requireKey() ?: return@withLock ApiResult.Failure(ApiError.MissingApiKey)
            val now = clock()
            val stored = addressDao.getByEmail(email)
            if (stored != null && stored.toDomain().isExpiredAt(now)) {
                markExpired(email)
                return@withLock ApiResult.Failure(ApiError.ExpiredAddress)
            }

            when (val result = api.inbox(key, email)) {
                is ApiResult.Failure -> {
                    if (result.error == ApiError.ExpiredAddress) markExpired(email)
                    result
                }

                is ApiResult.Success -> {
                    val page = result.data
                    val fetchedAt = clock()
                    val snapshot = InboxSnapshot(
                        email = email,
                        messages = page.messages,
                        fetchedAtMillis = fetchedAt,
                        expiresAtSeconds = page.expiresAtSeconds,
                        tgOwned = page.tgOwned ?: false,
                    )
                    _inboxCache.update { it + (email to snapshot) }
                    addressDao.getByEmail(email)?.let { entity ->
                        addressDao.upsert(
                            entity.copy(
                                expiresAtSeconds = page.expiresAtSeconds ?: entity.expiresAtSeconds,
                                tgOwned = page.tgOwned ?: entity.tgOwned,
                                apiExpired = false,
                                lastCheckedAtMillis = fetchedAt,
                            ),
                        )
                    }
                    ApiResult.Success(snapshot)
                }
            }
        }
    }

    /**
     * Calls `read` for message [id]. The action marks the message as read on NoxFake, so the
     * cached inbox entry is updated to match.
     */
    suspend fun readMessage(email: String, id: String): ApiResult<EmailDetail> = withContext(ioDispatcher) {
        if (id.isBlank()) return@withContext ApiResult.Failure(ApiError.MissingMessageId)
        val key = requireKey() ?: return@withContext ApiResult.Failure(ApiError.MissingApiKey)
        when (val result = api.read(key, email, id)) {
            is ApiResult.Failure -> {
                if (result.error == ApiError.ExpiredAddress) markExpired(email)
                result
            }

            is ApiResult.Success -> {
                _inboxCache.update { cache ->
                    val snapshot = cache[email] ?: return@update cache
                    val updatedMessages = snapshot.messages.map { message ->
                        if (message.id == id) message.copy(read = true) else message
                    }
                    cache + (email to snapshot.copy(messages = updatedMessages))
                }
                result
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------------------------

    private fun requireKey(): String? = securePreferences.getApiKey()?.takeIf { it.isNotBlank() }

    private suspend fun markExpired(email: String) {
        addressDao.getByEmail(email)?.let { entity ->
            if (!entity.apiExpired) {
                addressDao.upsert(entity.copy(apiExpired = true, lastCheckedAtMillis = clock()))
            }
        }
    }

    private suspend fun clearLocalDataInternal() {
        addressDao.deleteAll()
        _inboxCache.value = emptyMap()
        userPreferences.setSelectedEmail(null)
    }
}

private fun AddressEntity.toDomain(): TempAddress = TempAddress(
    email = email,
    createdAtMillis = createdAtMillis,
    expiresAtSeconds = expiresAtSeconds,
    sessionTtlSeconds = sessionTtlSeconds,
    isActive = isActive,
    apiExpired = apiExpired,
    tgOwned = tgOwned,
    lastCheckedAtMillis = lastCheckedAtMillis,
    lastSelectedAtMillis = lastSelectedAtMillis,
)
