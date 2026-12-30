package com.noxmail.data.repository

import com.noxmail.data.api.RateLimitManager
import com.noxmail.data.database.AddressEntity
import com.noxmail.data.preferences.SecurePreferences
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.GeneratedAddress
import com.noxmail.domain.model.InboxPage
import com.noxmail.domain.model.RateLimitState
import com.noxmail.testutil.FakeAddressDao
import com.noxmail.testutil.FakeCipher
import com.noxmail.testutil.FakeNoxApi
import com.noxmail.testutil.InMemoryKeyValueStore
import com.noxmail.testutil.InMemorySharedPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EmailRepositoryTest {

    private val api = FakeNoxApi()
    private val dao = FakeAddressDao()
    private val keyStore = InMemoryKeyValueStore()
    private val secure = SecurePreferences(keyStore, FakeCipher())
    private val sharedPrefs = InMemorySharedPreferences()
    private val prefs = UserPreferences(sharedPrefs)
    private var nowMillis = 1_700_000_000_000L
    private val rateLimit = RateLimitManager(prefs, clock = { nowMillis })

    private fun repository(dispatcher: kotlinx.coroutines.CoroutineDispatcher) = EmailRepository(
        api = api,
        addressDao = dao,
        securePreferences = secure,
        userPreferences = prefs,
        rateLimitManager = rateLimit,
        ioDispatcher = dispatcher,
        clock = { nowMillis },
    )

    private fun withRepository(block: suspend TestScope.(EmailRepository) -> Unit) = runTest {
        block(repository(UnconfinedTestDispatcher(testScheduler)))
    }

    private suspend fun seedAddress(
        repo: EmailRepository,
        email: String,
        expiresAt: Long? = 1_900_000_000L,
        isActive: Boolean = true,
        apiExpired: Boolean = false,
        tgOwned: Boolean = false,
        selected: Boolean = true,
    ): AddressEntity {
        val entity = AddressEntity(
            email = email,
            createdAtMillis = nowMillis,
            expiresAtSeconds = expiresAt,
            sessionTtlSeconds = 3600L,
            isActive = isActive,
            apiExpired = apiExpired,
            tgOwned = tgOwned,
            lastCheckedAtMillis = null,
            lastSelectedAtMillis = nowMillis,
        )
        dao.upsert(entity)
        if (selected) prefs.setSelectedEmail(email)
        return entity
    }

    // -----------------------------------------------------------------------------------------
    // API key lifecycle
    // -----------------------------------------------------------------------------------------

    @Test
    fun `validating a new key stores it and clears data that belonged to the old key`() = withRepository { repo ->
        secure.saveApiKey("old-key")
        prefs.saveRateLimit(RateLimitState(60, 10, nowMillis / 1000L + 500L, nowMillis))
        val reloadedRateLimit = RateLimitManager(prefs, clock = { nowMillis })
        val repoWithLimit = EmailRepository(api, dao, secure, prefs, reloadedRateLimit, UnconfinedTestDispatcher(testScheduler), { nowMillis })

        seedAddress(repoWithLimit, "old@nox.test")
        api.inboxResult = ApiResult.Success(InboxPage(emptyList(), null, false))
        repoWithLimit.refreshInbox("old@nox.test")
        assertTrue(repoWithLimit.inboxCache.value.containsKey("old@nox.test"))

        api.validateResult = ApiResult.Success(com.noxmail.domain.model.ServiceStats(1, 1, 0))
        val result = repoWithLimit.validateAndSaveApiKey("  new-key  ")

        assertTrue(result is ApiResult.Success)
        assertEquals(listOf("new-key"), api.validateCalls)
        assertEquals("new-key", secure.getApiKey())
        assertTrue(dao.stored.isEmpty())
        assertNull(prefs.selectedEmail.value)
        assertTrue(repoWithLimit.inboxCache.value.isEmpty())
        assertEquals(RateLimitState.Unknown, reloadedRateLimit.state.value)
        assertEquals(RateLimitState.Unknown, prefs.loadRateLimit())
    }

    @Test
    fun `validating the same key keeps addresses and budget`() = withRepository { repo ->
        secure.saveApiKey("same-key")
        prefs.saveRateLimit(RateLimitState(60, 10, nowMillis / 1000L + 500L, nowMillis))
        val manager = RateLimitManager(prefs, clock = { nowMillis })
        val repoWithLimit = EmailRepository(api, dao, secure, prefs, manager, UnconfinedTestDispatcher(testScheduler), { nowMillis })
        seedAddress(repoWithLimit, "keep@nox.test")

        val result = repoWithLimit.validateAndSaveApiKey("same-key")

        assertTrue(result is ApiResult.Success)
        assertEquals(1, dao.stored.size)
        assertEquals("keep@nox.test", prefs.selectedEmail.value)
        assertEquals(10, manager.state.value.remaining)
    }

    @Test
    fun `failed key validation changes nothing`() = withRepository { repo ->
        secure.saveApiKey("old-key")
        seedAddress(repo, "old@nox.test")
        api.validateResult = ApiResult.Failure(ApiError.InvalidApiKey)

        val result = repo.validateAndSaveApiKey("bad-key")

        assertEquals(ApiResult.Failure(ApiError.InvalidApiKey), result)
        assertEquals("old-key", secure.getApiKey())
        assertEquals(1, dao.stored.size)
        assertEquals("old@nox.test", prefs.selectedEmail.value)
    }

    @Test
    fun `blank key is rejected without calling the API`() = withRepository { repo ->
        val result = repo.validateAndSaveApiKey("   ")
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), result)
        assertTrue(api.validateCalls.isEmpty())
        assertFalse(repo.hasApiKey())
    }

    @Test
    fun `removeApiKey clears key local data cache selection and budget`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.inboxResult = ApiResult.Success(InboxPage(emptyList(), null, false))
        repo.refreshInbox("a@nox.test")
        prefs.saveRateLimit(RateLimitState(60, 5, nowMillis / 1000L + 500L, nowMillis))

        val result = repo.removeApiKey()

        assertEquals(Unit, result)
        assertFalse(repo.hasApiKey())
        assertNull(secure.getApiKey())
        assertTrue(dao.stored.isEmpty())
        assertNull(prefs.selectedEmail.value)
        assertTrue(repo.inboxCache.value.isEmpty())
        assertEquals(RateLimitState.Unknown, prefs.loadRateLimit())
    }

    @Test
    fun `repository without key refuses API operations without network calls`() = withRepository { repo ->
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.generateAddress())
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.refreshInbox("a@nox.test"))
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.readMessage("a@nox.test", "m1"))
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.extendAddress("a@nox.test"))
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.deleteAddressRemotely("a@nox.test"))
        assertEquals(ApiResult.Failure(ApiError.MissingApiKey), repo.checkAddressStatus("a@nox.test"))
        assertTrue(api.generateCalls.isEmpty())
        assertTrue(api.inboxCalls.isEmpty())
        assertTrue(api.readCalls.isEmpty())
        assertTrue(api.extendCalls.isEmpty())
        assertTrue(api.deleteCalls.isEmpty())
        assertTrue(api.statusCalls.isEmpty())
    }

    // -----------------------------------------------------------------------------------------
    // Addresses
    // -----------------------------------------------------------------------------------------

    @Test
    fun `generateAddress stores active address and selects it`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        api.generateResult = ApiResult.Success(GeneratedAddress("gen@nox.test", 1_900_000_000L, 3600L))

        val result = repo.generateAddress()

        val address = (result as ApiResult.Success).data
        assertEquals("gen@nox.test", address.email)
        assertTrue(address.isActive)
        assertEquals(1_900_000_000L, address.expiresAtSeconds)
        assertEquals(3600L, address.sessionTtlSeconds)
        assertEquals(nowMillis, address.lastCheckedAtMillis)
        assertEquals("gen@nox.test", prefs.selectedEmail.value)
        assertEquals(listOf("key-1"), api.generateCalls)
        assertEquals("gen@nox.test", dao.stored.single().email)
    }

    @Test
    fun `generateAddress failure stores nothing`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        api.generateResult = ApiResult.Failure(ApiError.RateLimited(123L))

        val result = repo.generateAddress()

        assertEquals(ApiResult.Failure(ApiError.RateLimited(123L)), result)
        assertTrue(dao.stored.isEmpty())
        assertNull(prefs.selectedEmail.value)
    }

    @Test
    fun `selectAddress keeps first creation time and marks active`() = withRepository { repo ->
        seedAddress(repo, "a@nox.test", isActive = false, selected = false)
        nowMillis += 5_000L

        assertTrue(repo.selectAddress("a@nox.test"))

        val stored = dao.stored.single()
        assertTrue(stored.isActive)
        assertEquals(nowMillis, stored.lastSelectedAtMillis)
        assertEquals(nowMillis - 5_000L, stored.createdAtMillis)
        assertEquals("a@nox.test", prefs.selectedEmail.value)
        assertFalse(repo.selectAddress("missing@nox.test"))
        assertEquals("a@nox.test", prefs.selectedEmail.value)
    }

    @Test
    fun `removeFromAddresses hides address from workspace but keeps history and selects next active`() = withRepository { repo ->
        seedAddress(repo, "one@nox.test", selected = true)
        val two = seedAddress(repo, "two@nox.test", selected = false)
        dao.upsert(two.copy(lastSelectedAtMillis = null))

        repo.removeFromAddresses("one@nox.test")

        val one = dao.getByEmail("one@nox.test")!!
        assertFalse(one.isActive)
        assertEquals(2, dao.stored.size)
        assertEquals("two@nox.test", prefs.selectedEmail.value)
        assertEquals(listOf("two@nox.test"), repo.activeAddresses.first().map { it.email })
        assertEquals(2, repo.allAddresses.first().size)
    }

    @Test
    fun `removeFromAddresses clears selection when nothing else is active`() = withRepository { repo ->
        seedAddress(repo, "only@nox.test")
        repo.removeFromAddresses("only@nox.test")
        assertNull(prefs.selectedEmail.value)
        assertEquals(1, dao.stored.size)
    }

    @Test
    fun `removeLocalRecord forgets address and its cached inbox only`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test", selected = true)
        seedAddress(repo, "b@nox.test", selected = false)
        api.inboxResult = ApiResult.Success(InboxPage(emptyList(), null, false))
        repo.refreshInbox("a@nox.test")

        repo.removeLocalRecord("a@nox.test")

        assertNull(dao.getByEmail("a@nox.test"))
        assertFalse(repo.inboxCache.value.containsKey("a@nox.test"))
        assertEquals("b@nox.test", prefs.selectedEmail.value)
        assertEquals(1, dao.stored.size)
        assertTrue(secure.hasApiKey())
        assertTrue(api.deleteCalls.isEmpty())
    }

    @Test
    fun `clearLocalHistory removes records cache and selection but keeps key and budget`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        prefs.saveRateLimit(RateLimitState(60, 7, nowMillis / 1000L + 100L, nowMillis))
        seedAddress(repo, "a@nox.test")
        api.inboxResult = ApiResult.Success(InboxPage(emptyList(), null, false))
        repo.refreshInbox("a@nox.test")

        repo.clearLocalHistory()

        assertTrue(dao.stored.isEmpty())
        assertTrue(repo.inboxCache.value.isEmpty())
        assertNull(prefs.selectedEmail.value)
        assertEquals("key-1", secure.getApiKey())
        assertEquals(7, prefs.loadRateLimit().remaining)
    }

    @Test
    fun `deleteAddressRemotely removes local record only when API succeeds`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.deleteResult = ApiResult.Failure(ApiError.TelegramOwned)

        val failed = repo.deleteAddressRemotely("a@nox.test")
        assertEquals(ApiResult.Failure(ApiError.TelegramOwned), failed)
        assertNotNull(dao.getByEmail("a@nox.test"))

        api.deleteResult = ApiResult.Success(Unit)
        val ok = repo.deleteAddressRemotely("a@nox.test")
        assertEquals(ApiResult.Success(Unit), ok)
        assertNull(dao.getByEmail("a@nox.test"))
        assertNull(prefs.selectedEmail.value)
        assertEquals(2, api.deleteCalls.size)
    }

    @Test
    fun `extendAddress updates expiry and clears apiExpired`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test", apiExpired = true)
        api.extendResult = ApiResult.Success(ExtendedExpiry(1_950_000_000L))

        val result = repo.extendAddress("a@nox.test")

        assertEquals(ApiResult.Success(ExtendedExpiry(1_950_000_000L)), result)
        val stored = dao.getByEmail("a@nox.test")!!
        assertEquals(1_950_000_000L, stored.expiresAtSeconds)
        assertFalse(stored.apiExpired)
        assertEquals(nowMillis, stored.lastCheckedAtMillis)
    }

    @Test
    fun `extendAddress failure ExpiredAddress marks address expired`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.extendResult = ApiResult.Failure(ApiError.ExpiredAddress)

        val result = repo.extendAddress("a@nox.test")

        assertEquals(ApiResult.Failure(ApiError.ExpiredAddress), result)
        assertTrue(dao.getByEmail("a@nox.test")!!.apiExpired)
    }

    @Test
    fun `checkAddressStatus updates stored facts on active address`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test", expiresAt = 1_800_000_000L)
        api.statusResult = ApiResult.Success(
            AddressStatus(
                email = "a@nox.test",
                loggedIn = true,
                expiresAtSeconds = 1_950_000_000L,
                expired = false,
                tgOwned = true,
                sessionTtlSeconds = 1800L,
            ),
        )

        val result = repo.checkAddressStatus("a@nox.test")

        assertTrue(result is ApiResult.Success)
        val stored = dao.getByEmail("a@nox.test")!!
        assertEquals(1_950_000_000L, stored.expiresAtSeconds)
        assertEquals(1800L, stored.sessionTtlSeconds)
        assertTrue(stored.tgOwned)
        assertFalse(stored.apiExpired)
        assertEquals(nowMillis, stored.lastCheckedAtMillis)
    }

    @Test
    fun `checkAddressStatus reports expired addresses as failure and marks them`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.statusResult = ApiResult.Failure(ApiError.ExpiredAddress)

        val result = repo.checkAddressStatus("a@nox.test")

        assertEquals(ApiResult.Failure(ApiError.ExpiredAddress), result)
        assertTrue(dao.getByEmail("a@nox.test")!!.apiExpired)
    }

    // -----------------------------------------------------------------------------------------
    // Inbox and reader
    // -----------------------------------------------------------------------------------------

    @Test
    fun `refreshInbox caches snapshot and updates expiry and telegram ownership`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test", expiresAt = 1_800_000_000L)
        api.inboxResult = ApiResult.Success(
            InboxPage(
                messages = listOf(
                    com.noxmail.domain.model.EmailSummary("m1", "s@x.test", "Hi", 1_700_000_000L, false),
                ),
                expiresAtSeconds = 1_900_000_000L,
                tgOwned = true,
            ),
        )

        val result = repo.refreshInbox("a@nox.test")

        val snapshot = (result as ApiResult.Success).data
        assertEquals("a@nox.test", snapshot.email)
        assertEquals(1, snapshot.messages.size)
        assertEquals(nowMillis, snapshot.fetchedAtMillis)
        assertEquals(snapshot, repo.inboxCache.value["a@nox.test"])
        val stored = dao.getByEmail("a@nox.test")!!
        assertEquals(1_900_000_000L, stored.expiresAtSeconds)
        assertTrue(stored.tgOwned)
        assertFalse(stored.apiExpired)
        assertEquals(listOf("key-1" to "a@nox.test"), api.inboxCalls)
    }

    @Test
    fun `refreshInbox does not call API for locally expired address and marks it`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test", expiresAt = nowMillis / 1000L - 10L)

        val result = repo.refreshInbox("a@nox.test")

        assertEquals(ApiResult.Failure(ApiError.ExpiredAddress), result)
        assertTrue(api.inboxCalls.isEmpty())
        assertTrue(dao.getByEmail("a@nox.test")!!.apiExpired)
        assertNull(repo.inboxCache.value["a@nox.test"])
    }

    @Test
    fun `refreshInbox marks address expired when API says expired`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.inboxResult = ApiResult.Failure(ApiError.ExpiredAddress)

        val result = repo.refreshInbox("a@nox.test")

        assertEquals(ApiResult.Failure(ApiError.ExpiredAddress), result)
        assertTrue(dao.getByEmail("a@nox.test")!!.apiExpired)
        assertNull(repo.inboxCache.value["a@nox.test"])
    }

    @Test
    fun `refreshInbox failure keeps previous cache intact`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.inboxResult = ApiResult.Success(InboxPage(emptyList(), 1_900_000_000L, false))
        repo.refreshInbox("a@nox.test")
        val cached = repo.inboxCache.value["a@nox.test"]

        api.inboxResult = ApiResult.Failure(ApiError.Network)
        val result = repo.refreshInbox("a@nox.test")

        assertEquals(ApiResult.Failure(ApiError.Network), result)
        assertEquals(cached, repo.inboxCache.value["a@nox.test"])
    }

    @Test
    fun `readMessage marks message read in cached inbox and returns detail`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        seedAddress(repo, "a@nox.test")
        api.inboxResult = ApiResult.Success(
            InboxPage(
                messages = listOf(
                    com.noxmail.domain.model.EmailSummary("m1", "s@x.test", "One", 1L, false),
                    com.noxmail.domain.model.EmailSummary("m2", "s@x.test", "Two", 2L, false),
                ),
                expiresAtSeconds = 1_900_000_000L,
                tgOwned = false,
            ),
        )
        repo.refreshInbox("a@nox.test")
        val detail = EmailDetail("m1", "s@x.test", "One", "text", "<p>html</p>", 1L, true)
        api.readResult = ApiResult.Success(detail)

        val result = repo.readMessage("a@nox.test", "m1")

        assertEquals(ApiResult.Success(detail), result)
        val messages = repo.inboxCache.value["a@nox.test"]!!.messages
        assertEquals(listOf(true, false), messages.map { it.read })
        assertEquals(listOf(Triple("key-1", "a@nox.test", "m1")), api.readCalls)
    }

    @Test
    fun `readMessage with blank id fails without request`() = withRepository { repo ->
        secure.saveApiKey("key-1")
        val result = repo.readMessage("a@nox.test", "  ")
        assertEquals(ApiResult.Failure(ApiError.MissingMessageId), result)
        assertTrue(api.readCalls.isEmpty())
    }
}
