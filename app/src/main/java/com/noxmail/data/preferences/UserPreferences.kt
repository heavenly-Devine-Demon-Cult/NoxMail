package com.noxmail.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.noxmail.data.api.RateLimitStore
import com.noxmail.domain.model.RateLimitState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Non-secret preferences: the selected address, refresh behaviour, and the persisted snapshot of
 * the hourly request budget (so the shared budget survives restarts).
 */
class UserPreferences(
    private val prefs: SharedPreferences,
) : RateLimitStore {

    private val _selectedEmail = MutableStateFlow(prefs.getString(KEY_SELECTED_EMAIL, null)?.takeIf { it.isNotBlank() })
    val selectedEmail: StateFlow<String?> = _selectedEmail.asStateFlow()

    /** Minutes between automatic inbox checks while Inbox is open. `0` means automatic refresh is off. */
    private val _autoRefreshMinutes = MutableStateFlow(prefs.getInt(KEY_AUTO_REFRESH_MINUTES, DEFAULT_AUTO_REFRESH_MINUTES))
    val autoRefreshMinutes: StateFlow<Int> = _autoRefreshMinutes.asStateFlow()

    /** Whether opening Inbox should fetch the latest messages for the selected address. */
    private val _refreshOnOpen = MutableStateFlow(prefs.getBoolean(KEY_REFRESH_ON_OPEN, false))
    val refreshOnOpen: StateFlow<Boolean> = _refreshOnOpen.asStateFlow()

    fun setSelectedEmail(email: String?) {
        prefs.edit().apply {
            if (email == null) remove(KEY_SELECTED_EMAIL) else putString(KEY_SELECTED_EMAIL, email)
        }.apply()
        _selectedEmail.value = email
    }

    fun setAutoRefreshMinutes(minutes: Int) {
        val value = minutes.coerceIn(0, MAX_AUTO_REFRESH_MINUTES)
        prefs.edit().putInt(KEY_AUTO_REFRESH_MINUTES, value).apply()
        _autoRefreshMinutes.value = value
    }

    fun setRefreshOnOpen(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REFRESH_ON_OPEN, enabled).apply()
        _refreshOnOpen.value = enabled
    }

    override fun loadRateLimit(): RateLimitState {
        val limit = prefs.getInt(KEY_RL_LIMIT, UNSET_INT).takeIf { it >= 0 }
        val remaining = prefs.getInt(KEY_RL_REMAINING, UNSET_INT).takeIf { it >= 0 }
        val reset = prefs.getLong(KEY_RL_RESET, UNSET_LONG).takeIf { it >= 0 }
        val updated = prefs.getLong(KEY_RL_UPDATED, UNSET_LONG).takeIf { it >= 0 }
        return RateLimitState(
            limit = limit,
            remaining = remaining,
            resetAtEpochSeconds = reset,
            updatedAtMillis = updated,
        )
    }

    override fun saveRateLimit(state: RateLimitState) {
        prefs.edit().apply {
            putInt(KEY_RL_LIMIT, state.limit ?: UNSET_INT)
            putInt(KEY_RL_REMAINING, state.remaining ?: UNSET_INT)
            putLong(KEY_RL_RESET, state.resetAtEpochSeconds ?: UNSET_LONG)
            putLong(KEY_RL_UPDATED, state.updatedAtMillis ?: UNSET_LONG)
        }.apply()
    }

    companion object {
        const val PREFS_NAME = "noxmail_prefs"
        const val DEFAULT_AUTO_REFRESH_MINUTES = 0
        const val MAX_AUTO_REFRESH_MINUTES = 1440

        /** Selectable automatic refresh intervals, in minutes. `0` = off. */
        val AUTO_REFRESH_OPTIONS = listOf(0, 1, 5, 15, 30, 60)

        private const val KEY_SELECTED_EMAIL = "selected_email"
        private const val KEY_AUTO_REFRESH_MINUTES = "auto_refresh_minutes"
        private const val KEY_REFRESH_ON_OPEN = "refresh_on_open"
        private const val KEY_RL_LIMIT = "rate_limit_limit"
        private const val KEY_RL_REMAINING = "rate_limit_remaining"
        private const val KEY_RL_RESET = "rate_limit_reset"
        private const val KEY_RL_UPDATED = "rate_limit_updated"
        private const val UNSET_INT = -1
        private const val UNSET_LONG = -1L

        fun create(context: Context): UserPreferences {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return UserPreferences(prefs)
        }
    }
}
