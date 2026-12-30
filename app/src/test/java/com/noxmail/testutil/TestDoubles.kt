package com.noxmail.testutil

import android.content.SharedPreferences
import com.noxmail.data.api.NoxApi
import com.noxmail.data.api.RateLimitStore
import com.noxmail.data.database.AddressDao
import com.noxmail.data.database.AddressEntity
import com.noxmail.data.preferences.KeyValueStore
import com.noxmail.data.preferences.SecretCipher
import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.EmailSummary
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.GeneratedAddress
import com.noxmail.domain.model.InboxPage
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.ServiceStats
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [RateLimitStore] so budget tests can inspect what was persisted. */
class InMemoryRateLimitStore(initial: RateLimitState = RateLimitState.Unknown) : RateLimitStore {
    var stored: RateLimitState = initial
        private set

    override fun loadRateLimit(): RateLimitState = stored

    override fun saveRateLimit(state: RateLimitState) {
        stored = state
    }
}

/** In-memory [KeyValueStore] standing in for SharedPreferences. */
class InMemoryKeyValueStore : KeyValueStore {
    val values = LinkedHashMap<String, String>()

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }
}

/** Reversible fake cipher that prefixes values so tests can prove nothing is stored in plain text. */
class FakeCipher : SecretCipher {
    var failDecrypt = false

    override fun encrypt(plainText: String): String = PREFIX + plainText.reversed()

    override fun decrypt(cipherText: String): String? {
        if (failDecrypt) return null
        if (!cipherText.startsWith(PREFIX)) return null
        return cipherText.removePrefix(PREFIX).reversed()
    }

    companion object {
        const val PREFIX = "enc:v1:"
    }
}

/** Complete in-memory [AddressDao] with the same ordering rules as the Room queries. */
class FakeAddressDao : AddressDao {
    private val rows = MutableStateFlow<List<AddressEntity>>(emptyList())

    val stored: List<AddressEntity> get() = rows.value

    private val activeOrder = compareBy<AddressEntity>(
        { it.lastSelectedAtMillis == null },
        { -(it.lastSelectedAtMillis ?: 0L) },
        { -it.createdAtMillis },
        { it.email },
    )

    private val allOrder = compareBy<AddressEntity>(
        { -it.createdAtMillis },
        { it.email },
    )

    override fun observeAll(): Flow<List<AddressEntity>> =
        rows.map { list -> list.sortedWith(allOrder) }

    override fun observeActive(): Flow<List<AddressEntity>> =
        rows.map { list -> list.filter { it.isActive }.sortedWith(activeOrder) }

    override suspend fun getAll(): List<AddressEntity> = rows.value.sortedWith(allOrder)

    override suspend fun getActive(): List<AddressEntity> =
        rows.value.filter { it.isActive }.sortedWith(activeOrder)

    override suspend fun getByEmail(email: String): AddressEntity? =
        rows.value.firstOrNull { it.email == email }

    override suspend fun upsert(address: AddressEntity) {
        rows.value = rows.value.filterNot { it.email == address.email } + address
    }

    override suspend fun upsertAll(addresses: List<AddressEntity>) {
        val incoming = addresses.associateBy { it.email }
        rows.value = rows.value.filterNot { it.email in incoming } + addresses
    }

    override suspend fun deleteByEmail(email: String) {
        rows.value = rows.value.filterNot { it.email == email }
    }

    override suspend fun deleteAll() {
        rows.value = emptyList()
    }
}

/**
 * Scriptable [NoxApi]. Every call is recorded and answered with the configured result.
 * A call gate can be installed to keep a request "in flight" while a test checks single-flight
 * behaviour.
 */
class FakeNoxApi : NoxApi {
    val validateCalls = mutableListOf<String>()
    val generateCalls = mutableListOf<String>()
    val inboxCalls = mutableListOf<Pair<String, String>>()
    val readCalls = mutableListOf<Triple<String, String, String>>()
    val extendCalls = mutableListOf<Pair<String, String>>()
    val deleteCalls = mutableListOf<Pair<String, String>>()
    val statusCalls = mutableListOf<Pair<String, String>>()

    var validateResult: ApiResult<ServiceStats> = ApiResult.Success(ServiceStats(10, 5, 5))
    var generateResult: ApiResult<GeneratedAddress> = ApiResult.Success(
        GeneratedAddress("fresh@nox.test", 1_900_000_000L, 3600L),
    )
    var inboxResult: ApiResult<InboxPage> = ApiResult.Success(
        InboxPage(
            messages = listOf(
                EmailSummary(
                    id = "m1",
                    from = "Sender <sender@example.test>",
                    subject = "Hello",
                    receivedAtSeconds = 1_700_000_000L,
                    read = false,
                ),
            ),
            expiresAtSeconds = 1_900_000_000L,
            tgOwned = false,
        ),
    )
    var readResult: ApiResult<EmailDetail> = ApiResult.Success(
        EmailDetail(
            id = "m1",
            from = "Sender <sender@example.test>",
            subject = "Hello",
            bodyText = "Plain body",
            bodyHtml = "<p>Hello <b>world</b></p>",
            receivedAtSeconds = 1_700_000_000L,
            read = true,
        ),
    )
    var extendResult: ApiResult<ExtendedExpiry> = ApiResult.Success(ExtendedExpiry(1_900_000_600L))
    var deleteResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var statusResult: ApiResult<AddressStatus> = ApiResult.Success(
        AddressStatus(
            email = null,
            loggedIn = true,
            expiresAtSeconds = 1_900_000_000L,
            expired = false,
            tgOwned = false,
            sessionTtlSeconds = 3600L,
        ),
    )

    var validateGate: CompletableDeferred<Unit>? = null
    var inboxGate: CompletableDeferred<Unit>? = null

    override suspend fun validateKey(apiKey: String): ApiResult<ServiceStats> {
        validateCalls += apiKey
        validateGate?.await()
        return validateResult
    }

    override suspend fun generate(apiKey: String): ApiResult<GeneratedAddress> {
        generateCalls += apiKey
        return generateResult
    }

    override suspend fun inbox(apiKey: String, email: String): ApiResult<InboxPage> {
        inboxCalls += apiKey to email
        inboxGate?.await()
        return inboxResult
    }

    override suspend fun read(apiKey: String, email: String, id: String): ApiResult<EmailDetail> {
        readCalls += Triple(apiKey, email, id)
        return readResult
    }

    override suspend fun extend(apiKey: String, email: String): ApiResult<ExtendedExpiry> {
        extendCalls += apiKey to email
        return extendResult
    }

    override suspend fun delete(apiKey: String, email: String): ApiResult<Unit> {
        deleteCalls += apiKey to email
        return deleteResult
    }

    override suspend fun status(apiKey: String, email: String): ApiResult<AddressStatus> {
        statusCalls += apiKey to email
        return statusResult
    }

    fun failEverything(error: ApiError) {
        validateResult = ApiResult.Failure(error)
        generateResult = ApiResult.Failure(error)
        inboxResult = ApiResult.Failure(error)
        readResult = ApiResult.Failure(error)
        extendResult = ApiResult.Failure(error)
        deleteResult = ApiResult.Failure(error)
        statusResult = ApiResult.Failure(error)
    }
}

/** Minimal in-memory [SharedPreferences] for exercising [com.noxmail.data.preferences.UserPreferences]. */
class InMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)

    override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue

    override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue

    override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = data.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removals = HashSet<String>()
        private var clearAll = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            pending[key] = value
            removals.remove(key)
        }

        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            pending[key] = values?.toSet()
            removals.remove(key)
        }

        override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
            pending[key] = value
            removals.remove(key)
        }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
            pending[key] = value
            removals.remove(key)
        }

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
            pending[key] = value
            removals.remove(key)
        }

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
            pending[key] = value
            removals.remove(key)
        }

        override fun remove(key: String): SharedPreferences.Editor = apply {
            removals += key
            pending.remove(key)
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearAll = true
            pending.clear()
            removals.clear()
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearAll) data.clear()
            removals.forEach { data.remove(it) }
            pending.forEach { (key, value) ->
                if (value == null) data.remove(key) else data[key] = value
            }
        }
    }
}
