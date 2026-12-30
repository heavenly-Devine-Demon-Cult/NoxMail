package com.noxmail.testutil

import com.noxmail.data.api.RateLimitManager
import com.noxmail.data.database.AddressEntity
import com.noxmail.data.preferences.SecurePreferences
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.data.repository.EmailRepository
import kotlinx.coroutines.CoroutineDispatcher

/** Wires real repository/preferences/rate-limit classes to in-memory fakes for ViewModel tests. */
class RepositoryHarness(
    val api: FakeNoxApi = FakeNoxApi(),
    val dao: FakeAddressDao = FakeAddressDao(),
    val keyStore: InMemoryKeyValueStore = InMemoryKeyValueStore(),
    val sharedPrefs: InMemorySharedPreferences = InMemorySharedPreferences(),
) {
    val secure = SecurePreferences(keyStore, FakeCipher())
    val prefs = UserPreferences(sharedPrefs)
    var nowMillis: Long = 1_700_000_000_000L
    val rateLimit = RateLimitManager(prefs, clock = { nowMillis })

    fun repository(dispatcher: CoroutineDispatcher): EmailRepository = EmailRepository(
        api = api,
        addressDao = dao,
        securePreferences = secure,
        userPreferences = prefs,
        rateLimitManager = rateLimit,
        ioDispatcher = dispatcher,
        clock = { nowMillis },
    )

    suspend fun seedAddress(
        email: String,
        expiresAtSeconds: Long? = 1_900_000_000L,
        isActive: Boolean = true,
        apiExpired: Boolean = false,
        tgOwned: Boolean = false,
        selected: Boolean = true,
        lastSelectedAtMillis: Long? = nowMillis,
        createdAtMillis: Long = nowMillis,
    ): AddressEntity {
        val entity = AddressEntity(
            email = email,
            createdAtMillis = createdAtMillis,
            expiresAtSeconds = expiresAtSeconds,
            sessionTtlSeconds = 3600L,
            isActive = isActive,
            apiExpired = apiExpired,
            tgOwned = tgOwned,
            lastCheckedAtMillis = null,
            lastSelectedAtMillis = lastSelectedAtMillis,
        )
        dao.upsert(entity)
        if (selected) prefs.setSelectedEmail(email)
        return entity
    }
}
