package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.walletDataStore by preferencesDataStore(name = "wallet_capture_prefs")

data class AllowlistApp(
    val id: String,
    val displayName: String,
    val packageName: String,
    val enabledByDefault: Boolean,
    val parserId: String
)

class PreferencesStore(private val context: Context) {
    private object Keys {
        val ALLOWLIST_PACKAGES = stringSetPreferencesKey("allowlist_packages")
        val ALLOWLIST_INITIALIZED = booleanPreferencesKey("allowlist_initialized")
        val RAW_RETENTION_DAYS = intPreferencesKey("raw_retention_days")
        val LAST_HEARTBEAT_MS = longPreferencesKey("last_heartbeat_ms")
        val LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
        val CURRENCY_PREFIX = stringPreferencesKey("currency_prefix")
        val NUDGE_TIMESTAMPS = stringPreferencesKey("nudge_timestamps_csv")
        val DISMISSED_NUDGES = stringSetPreferencesKey("dismissed_nudges")
        val SETUP_BANNER_DISMISSED = booleanPreferencesKey("setup_banner_dismissed")
        val RESOLVED_WALLET_EMAIL = stringPreferencesKey("resolved_wallet_email")
        val RESOLVED_WALLET_ID = stringPreferencesKey("resolved_wallet_id")
    }

    val bundledApps: List<AllowlistApp> by lazy { loadBundledAllowlist() }

    val allowlistPackagesFlow: Flow<Set<String>> = context.walletDataStore.data.map { prefs ->
        val initialized = prefs[Keys.ALLOWLIST_INITIALIZED] ?: false
        val saved = prefs[Keys.ALLOWLIST_PACKAGES]
        if (!initialized || saved == null) {
            defaultEnabledPackages()
        } else {
            saved
        }
    }

    val rawRetentionDaysFlow: Flow<Int> = context.walletDataStore.data.map {
        it[Keys.RAW_RETENTION_DAYS] ?: 30
    }

    val lastHeartbeatMsFlow: Flow<Long> = context.walletDataStore.data.map {
        it[Keys.LAST_HEARTBEAT_MS] ?: 0L
    }

    val lastSyncMsFlow: Flow<Long> = context.walletDataStore.data.map {
        it[Keys.LAST_SYNC_MS] ?: 0L
    }

    val currencyPrefixFlow: Flow<String> = context.walletDataStore.data.map {
        it[Keys.CURRENCY_PREFIX] ?: "Rp"
    }

    val setupBannerDismissedFlow: Flow<Boolean> = context.walletDataStore.data.map {
        it[Keys.SETUP_BANNER_DISMISSED] ?: false
    }

    suspend fun getAllowlistPackages(): Set<String> = allowlistPackagesFlow.first()

    suspend fun setPackageEnabled(packageName: String, enabled: Boolean) {
        context.walletDataStore.edit { prefs ->
            val current = (prefs[Keys.ALLOWLIST_PACKAGES] ?: defaultEnabledPackages()).toMutableSet()
            if (enabled) current.add(packageName) else current.remove(packageName)
            prefs[Keys.ALLOWLIST_PACKAGES] = current
            prefs[Keys.ALLOWLIST_INITIALIZED] = true
        }
    }

    suspend fun setRawRetentionDays(days: Int) {
        context.walletDataStore.edit { it[Keys.RAW_RETENTION_DAYS] = days.coerceIn(7, 365) }
    }

    suspend fun setCurrencyPrefix(prefix: String) {
        context.walletDataStore.edit { it[Keys.CURRENCY_PREFIX] = prefix.ifBlank { "Rp" } }
    }

    suspend fun updateHeartbeat(timestampMs: Long = System.currentTimeMillis()) {
        context.walletDataStore.edit { it[Keys.LAST_HEARTBEAT_MS] = timestampMs }
    }

    suspend fun updateLastSync(timestampMs: Long = System.currentTimeMillis()) {
        context.walletDataStore.edit { it[Keys.LAST_SYNC_MS] = timestampMs }
    }

    suspend fun setSetupBannerDismissed(dismissed: Boolean) {
        context.walletDataStore.edit { it[Keys.SETUP_BANNER_DISMISSED] = dismissed }
    }

    suspend fun getCachedWalletId(email: String): String? {
        val prefs = context.walletDataStore.data.first()
        val cachedEmail = prefs[Keys.RESOLVED_WALLET_EMAIL]
        val cachedId = prefs[Keys.RESOLVED_WALLET_ID]
        return if (cachedEmail == email && !cachedId.isNullOrBlank()) cachedId else null
    }

    suspend fun setCachedWalletId(email: String, walletId: String) {
        context.walletDataStore.edit {
            it[Keys.RESOLVED_WALLET_EMAIL] = email
            it[Keys.RESOLVED_WALLET_ID] = walletId
        }
    }

    suspend fun clearCachedWalletId() {
        context.walletDataStore.edit {
            it.remove(Keys.RESOLVED_WALLET_EMAIL)
            it.remove(Keys.RESOLVED_WALLET_ID)
        }
    }

    suspend fun getDismissedNudges(): Set<String> =
        context.walletDataStore.data.first()[Keys.DISMISSED_NUDGES] ?: emptySet()

    suspend fun markNudgeDismissed(expenseId: String) {
        context.walletDataStore.edit { prefs ->
            val current = (prefs[Keys.DISMISSED_NUDGES] ?: emptySet()).toMutableSet()
            current.add(expenseId)
            if (current.size > 200) {
                current.remove(current.first())
            }
            prefs[Keys.DISMISSED_NUDGES] = current
        }
    }

    suspend fun canSendNudgeAndRecord(nowMs: Long = System.currentTimeMillis()): Boolean {
        val oneHourAgo = nowMs - 3_600_000L
        var allowed = false
        context.walletDataStore.edit { prefs ->
            val raw = prefs[Keys.NUDGE_TIMESTAMPS].orEmpty()
            val recent = raw.split(",")
                .mapNotNull { it.toLongOrNull() }
                .filter { it >= oneHourAgo }
                .toMutableList()
            if (recent.size < 3) {
                recent.add(nowMs)
                allowed = true
                prefs[Keys.NUDGE_TIMESTAMPS] = recent.joinToString(",")
            }
        }
        return allowed
    }

    fun parserIdForPackage(packageName: String): String {
        val matched = bundledApps.firstOrNull { it.packageName == packageName }
        return matched?.parserId ?: "generic_id"
    }

    fun appLabelForPackage(packageName: String): String {
        return bundledApps.firstOrNull { it.packageName == packageName }?.id
            ?: packageName.substringAfterLast('.')
    }

    private fun defaultEnabledPackages(): Set<String> {
        val defaults = bundledApps.filter { it.enabledByDefault }.map { it.packageName }.toMutableSet()
        if (BuildConfig.DEBUG) {
            defaults.add("com.android.shell")
            defaults.add(context.packageName)
        }
        return defaults
    }

    private fun loadBundledAllowlist(): List<AllowlistApp> {
        return try {
            val json = context.assets.open("allowlist.json").bufferedReader().use { it.readText() }
            val array = JSONObject(json).getJSONArray("apps")
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                AllowlistApp(
                    id = obj.getString("id"),
                    displayName = obj.getString("displayName"),
                    packageName = obj.getString("packageName"),
                    enabledByDefault = obj.optBoolean("enabledByDefault", false),
                    parserId = obj.optString("parserId", "generic_id")
                )
            }
        } catch (_: Exception) {
            listOf(
                AllowlistApp(
                    id = "mybca",
                    displayName = "myBCA",
                    packageName = "com.bca.mybca.omni.android",
                    enabledByDefault = true,
                    parserId = "mybca"
                )
            )
        }
    }
}
