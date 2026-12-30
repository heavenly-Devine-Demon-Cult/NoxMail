package com.noxmail

import android.app.Application
import android.content.Context
import com.noxmail.data.api.NoxApi
import com.noxmail.data.api.NoxApiFactory
import com.noxmail.data.api.RateLimitManager
import com.noxmail.data.database.NoxDatabase
import com.noxmail.data.preferences.SecurePreferences
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.data.repository.EmailRepository
import kotlinx.coroutines.Dispatchers

/**
 * Manual dependency container. One instance lives for the whole process and owns the database,
 * encrypted key storage, shared rate-limit manager, API client and repository.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val securePreferences: SecurePreferences by lazy { SecurePreferences.create(appContext) }

    val userPreferences: UserPreferences by lazy { UserPreferences.create(appContext) }

    /** Shared hourly request budget for the current API key. */
    val rateLimitManager: RateLimitManager by lazy { RateLimitManager(userPreferences) }

    private val database: NoxDatabase by lazy { NoxDatabase.build(appContext) }

    private val api: NoxApi by lazy { NoxApiFactory.createClient(rateLimitManager) }

    val repository: EmailRepository by lazy {
        EmailRepository(
            api = api,
            addressDao = database.addressDao(),
            securePreferences = securePreferences,
            userPreferences = userPreferences,
            rateLimitManager = rateLimitManager,
            ioDispatcher = Dispatchers.IO,
        )
    }
}

class NoxMailApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
