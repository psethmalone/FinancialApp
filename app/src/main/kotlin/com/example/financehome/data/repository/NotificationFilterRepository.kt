/**
 * WHAT THIS FILE IS:
 * This is the "Notification & SMS Filter Manager" (a Repository). It decides which bank apps,
 * payment apps, and text-message keywords the app is allowed to listen to when automatically
 * capturing purchases from phone notifications.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Exposes `config` as a `StateFlow<NotificationFilterConfig>` so the Settings UI and the
 *   background NotificationListenerService stay synchronized.
 * - Saves your chosen app list, SMS toggle, and keyword list in `SharedPreferences`
 *   (`"finance_notification_filter_prefs"`).
 * - `DataBackupManager` exports and restores these filter preferences during backup/restore.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Adding or removing entries in `DEFAULT_MONITORED_PACKAGES`, `DEFAULT_SMS_KEYWORDS`,
 *   or `POPULAR_APPS` (for example, adding a local credit union's package ID or display name).
 * - LEAVE ALONE: Preference key strings (`KEY_*`) and the logic combining `disabled` + `monitored`.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Snapshot of the user's notification-monitoring rules (which apps, SMS toggle, keywords). */
data class NotificationFilterConfig(
    val monitoredPackages: Set<String>,
    val isSmsEnabled: Boolean,
    val smsKeywords: Set<String>,
    val requireDollarSignForSms: Boolean
)

/** Represents one app option shown in the "Monitored Apps" checklist screen. */
data class InstalledAppOption(
    val packageName: String,
    val appName: String,
    val isSmsApp: Boolean = false,
    val isPredefined: Boolean = false
)

/**
 * Singleton Repository managing which Android app package names and SMS keywords trigger
 * automatic transaction detection.
 */
@Singleton
class NotificationFilterRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // Key-value storage file on the phone for notification filter settings.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_notification_filter_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_MONITORED_PACKAGES = "monitored_packages"
        private const val KEY_DISABLED_PACKAGES = "disabled_packages"
        private const val KEY_SMS_ENABLED = "sms_enabled"
        private const val KEY_SMS_KEYWORDS = "sms_keywords"
        private const val KEY_REQUIRE_DOLLAR_SMS = "require_dollar_sms"
        private const val KEY_SMS_KEYWORDS_V65_SEEDED = "sms_keywords_v65_seeded"

        val DEFAULT_MONITORED_PACKAGES = setOf(
            "com.squareup.cash",
            "com.ally.mobile",
            "com.chase.sig.android",
            "com.fidelity.android",
            "com.konylabs.capitalone",
            "com.wf.wellsfargomobile",
            "com.infonow.bofa",
            "com.americanexpress.android.acctsvcs.us",
            "com.discoverfinancial.mobile",
            "com.citi.citimobile",
            "com.chime.android",
            "com.pnc.ecommerce.mobile",
            "com.tdbank",
            "com.huntington.m",
            "com.usaa.mobile.android.usaa",
            "com.venmo",
            "com.paypal.android.p2pmobile",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.samsung.android.app.message",
            "com.android.mms",
            "com.verizon.messaging",
            "com.google.android.apps.googlevoice",
            "com.att.android.mobile.attmessages",
            "com.motorola.messaging",
            "com.oneplus.mms",
            "com.textra",
            "org.fossify.messages",
            "com.p1.chompsms"
        )

        val DEFAULT_SMS_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.samsung.android.app.message",
            "com.android.mms",
            "com.verizon.messaging",
            "com.google.android.apps.googlevoice",
            "com.att.android.mobile.attmessages",
            "com.motorola.messaging",
            "com.oneplus.mms",
            "com.textra",
            "org.fossify.messages",
            "com.p1.chompsms",
            "com.whatsapp",
            "org.thoughtcrime.securesms"
        )

        val DEFAULT_SMS_KEYWORDS = setOf(
            "chase",
            "wells fargo",
            "citi",
            "citibank",
            "amex",
            "american express",
            "discover",
            "capital one",
            "bank of america",
            "bofa",
            "usaa",
            "navy federal",
            "pnc",
            "td bank",
            "huntington",
            "fidelity",
            "charles schwab",
            "credit union",
            "chime",
            "ally",
            "bank",
            "card",
            "debit",
            "credit",
            "purchase",
            "charged",
            "spent",
            "paid",
            "authorized",
            "approved",
            "alert",
            "fraud",
            "transaction",
            "deposit",
            "direct deposit",
            "payroll",
            "paycheck",
            "salary",
            "ach",
            "withdrawal",
            "zelle",
            "venmo",
            "cash app",
            "paypal",
            "acct",
            "account",
            "ending",
            "pos",
            "transfer",
            "payment",
            "posted",
            "credited",
            "debited",
            "usd"
        )

        val POPULAR_APPS = listOf(
            InstalledAppOption("com.google.android.apps.messaging", "Google Messages (SMS)", isSmsApp = true, isPredefined = true),
            InstalledAppOption("com.samsung.android.messaging", "Samsung Messages (SMS)", isSmsApp = true, isPredefined = true),
            InstalledAppOption("com.samsung.android.app.message", "Samsung Messages (Alt SMS)", isSmsApp = true, isPredefined = true),
            InstalledAppOption("com.android.mms", "Default Text Messages (SMS)", isSmsApp = true, isPredefined = true),
            InstalledAppOption("com.google.android.apps.googlevoice", "Google Voice (SMS)", isSmsApp = true, isPredefined = true),
            InstalledAppOption("com.squareup.cash", "Cash App", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.ally.mobile", "Ally Bank", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.chase.sig.android", "Chase Mobile", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.fidelity.android", "Fidelity Investments", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.konylabs.capitalone", "Capital One", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.wf.wellsfargomobile", "Wells Fargo", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.infonow.bofa", "Bank of America", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.americanexpress.android.acctsvcs.us", "American Express", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.discoverfinancial.mobile", "Discover Mobile", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.citi.citimobile", "Citi Mobile", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.chime.android", "Chime Banking", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.pnc.ecommerce.mobile", "PNC Bank", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.tdbank", "TD Bank", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.huntington.m", "Huntington Mobile", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.usaa.mobile.android.usaa", "USAA Mobile", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.venmo", "Venmo", isSmsApp = false, isPredefined = true),
            InstalledAppOption("com.paypal.android.p2pmobile", "PayPal", isSmsApp = false, isPredefined = true)
        )
    }

    // Internal mutable StateFlow initialized from SharedPreferences; `config` is read-only for screens.
    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<NotificationFilterConfig> = _config.asStateFlow()

    /** Reads saved monitored apps, SMS settings, and keywords, migrating existing installs with new SMS rules. */
    private fun loadConfig(): NotificationFilterConfig {
        val disabled = loadDisabledPackages()
        var packages = (prefs.getStringSet(KEY_MONITORED_PACKAGES, null) ?: DEFAULT_MONITORED_PACKAGES).toSet()
        val smsEnabled = prefs.getBoolean(KEY_SMS_ENABLED, true)
        var keywords = (prefs.getStringSet(KEY_SMS_KEYWORDS, null) ?: DEFAULT_SMS_KEYWORDS).toSet()
        val reqDollar = prefs.getBoolean(KEY_REQUIRE_DOLLAR_SMS, true)

        if (!prefs.getBoolean(KEY_SMS_KEYWORDS_V65_SEEDED, false)) {
            val upgradedKeywords = keywords + DEFAULT_SMS_KEYWORDS
            val upgradedPackages = packages + (DEFAULT_SMS_PACKAGES - disabled)
            val editor = prefs.edit().putBoolean(KEY_SMS_KEYWORDS_V65_SEEDED, true)
            if (prefs.contains(KEY_SMS_KEYWORDS)) {
                editor.putStringSet(KEY_SMS_KEYWORDS, upgradedKeywords)
            }
            if (prefs.contains(KEY_MONITORED_PACKAGES)) {
                editor.putStringSet(KEY_MONITORED_PACKAGES, upgradedPackages)
            }
            editor.apply()
            keywords = upgradedKeywords
            packages = upgradedPackages
        }

        return NotificationFilterConfig(
            monitoredPackages = packages,
            isSmsEnabled = smsEnabled,
            smsKeywords = keywords,
            requireDollarSignForSms = reqDollar
        )
    }

    /** Returns the set of apps the user explicitly turned OFF (so auto-matching won't re-enable them). */
    private fun loadDisabledPackages(): Set<String> =
        prefs.getStringSet(KEY_DISABLED_PACKAGES, emptySet())?.toSet() ?: emptySet()

    /**
     * Checks whether incoming notifications from [packageName] should be inspected for purchases.
     * Explicit user opt-outs (`disabled`) always win over default bank-name matching.
     */
    fun isPackageMonitored(packageName: String): Boolean {
        val current = _config.value
        val disabled = loadDisabledPackages()
        // Respect explicit opt-outs first so disabling a bank app really silences it.
        if (disabled.contains(packageName)) return false
        if (current.monitoredPackages.contains(packageName)) return true
        if (current.isSmsEnabled && isSmsApp(packageName)) return true
        // Auto-allow common banking apps by package-name keyword unless explicitly disabled.
        if (packageName.contains("cash", ignoreCase = true) ||
            packageName.contains("ally", ignoreCase = true) ||
            packageName.contains("chase", ignoreCase = true) ||
            packageName.contains("fidelity", ignoreCase = true) ||
            packageName.contains("capitalone", ignoreCase = true) ||
            packageName.contains("wellsfargo", ignoreCase = true) ||
            packageName.contains("bofa", ignoreCase = true) ||
            packageName.contains("discover", ignoreCase = true) ||
            packageName.contains("chime", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    /** Returns `true` if [packageName] looks like the phone's default SMS app or any known text app. */
    fun isSmsApp(packageName: String): Boolean {
        val defaultSmsPkg = runCatching {
            android.provider.Telephony.Sms.getDefaultSmsPackage(context)
        }.getOrNull()
        if (!defaultSmsPkg.isNullOrBlank() && packageName == defaultSmsPkg) return true
        return DEFAULT_SMS_PACKAGES.contains(packageName) ||
                packageName.contains("messaging", ignoreCase = true) ||
                packageName.contains("sms", ignoreCase = true) ||
                packageName.contains("mms", ignoreCase = true) ||
                packageName.endsWith(".message", ignoreCase = true) ||
                packageName.endsWith(".messages", ignoreCase = true)
    }

    /** Flips monitoring on or off for [packageName]. */
    fun togglePackageMonitored(packageName: String) {
        val currentlyEnabled = _config.value.monitoredPackages.contains(packageName)
        setPackageMonitored(packageName, !currentlyEnabled)
    }

    /** Enables or disables [packageName] and updates the explicit opt-out set accordingly. */
    fun setPackageMonitored(packageName: String, enabled: Boolean) {
        val current = _config.value.monitoredPackages.toMutableSet()
        val disabled = loadDisabledPackages().toMutableSet()
        if (enabled) {
            current.add(packageName)
            disabled.remove(packageName)
        } else {
            current.remove(packageName)
            disabled.add(packageName)
        }
        prefs.edit().putStringSet(KEY_DISABLED_PACKAGES, disabled).apply()
        savePackages(current)
    }

    /** Turns SMS text-message transaction scanning on or off. */
    fun setSmsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMS_ENABLED, enabled).apply()
        _config.value = _config.value.copy(isSmsEnabled = enabled)
    }

    /** Toggles whether SMS messages must contain a `$` dollar sign to avoid false positives. */
    fun setRequireDollarSignForSms(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REQUIRE_DOLLAR_SMS, enabled).apply()
        _config.value = _config.value.copy(requireDollarSignForSms = enabled)
    }

    /** Adds a custom lowercase SMS keyword (e.g., a bank name) to the monitored keyword set. */
    fun addSmsKeyword(keyword: String) {
        val trimmed = keyword.trim().lowercase()
        if (trimmed.isEmpty()) return
        val current = _config.value.smsKeywords.toMutableSet()
        current.add(trimmed)
        saveKeywords(current)
    }

    /** Removes a keyword from the SMS trigger list. */
    fun removeSmsKeyword(keyword: String) {
        val trimmed = keyword.trim().lowercase()
        val current = _config.value.smsKeywords.toMutableSet()
        current.remove(trimmed)
        saveKeywords(current)
    }

    /** Restores the SMS keyword set back to [DEFAULT_SMS_KEYWORDS]. */
    fun resetKeywordsToDefault() {
        saveKeywords(DEFAULT_SMS_KEYWORDS)
    }

    /** Saves an entire [NotificationFilterConfig] at once (used when restoring backups or defaults). */
    fun saveFullConfig(config: NotificationFilterConfig) {
        prefs.edit()
            .putStringSet(KEY_MONITORED_PACKAGES, config.monitoredPackages)
            .putBoolean(KEY_SMS_ENABLED, config.isSmsEnabled)
            .putStringSet(KEY_SMS_KEYWORDS, config.smsKeywords)
            .putBoolean(KEY_REQUIRE_DOLLAR_SMS, config.requireDollarSignForSms)
            .apply()
        _config.value = config
    }

    /** Clears explicit opt-outs and resets monitored apps, SMS, and keywords to factory defaults. */
    fun resetToDefaults() {
        prefs.edit().remove(KEY_DISABLED_PACKAGES).apply()
        saveFullConfig(
            NotificationFilterConfig(
                monitoredPackages = DEFAULT_MONITORED_PACKAGES,
                isSmsEnabled = true,
                smsKeywords = DEFAULT_SMS_KEYWORDS,
                requireDollarSignForSms = true
            )
        )
    }

    /** Persists the monitored package set and pushes it to `config`. */
    private fun savePackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_MONITORED_PACKAGES, packages).apply()
        _config.value = _config.value.copy(monitoredPackages = packages)
    }

    /** Persists the SMS keyword set and pushes it to `config`. */
    private fun saveKeywords(keywords: Set<String>) {
        prefs.edit().putStringSet(KEY_SMS_KEYWORDS, keywords).apply()
        _config.value = _config.value.copy(smsKeywords = keywords)
    }
}
