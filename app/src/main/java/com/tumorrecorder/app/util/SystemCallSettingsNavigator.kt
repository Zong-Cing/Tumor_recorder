package com.tumorrecorder.app.util

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.util.Log
import android.widget.Toast

internal data class CallSettingsTarget(
    val action: String? = null,
    val packageName: String? = null,
    val className: String? = null
) {
    fun toIntent(): Intent {
        val intent = if (action != null) Intent(action) else Intent()
        if (!packageName.isNullOrBlank() && !className.isNullOrBlank()) {
            intent.component = ComponentName(packageName, className)
        }
        return intent
    }
}

/**
 * Opens Android's underlying system telephony call settings (Call Forwarding / 來電轉接,
 * Call Waiting / 插播, Voicemail, and Dual-SIM Calling Accounts) without requiring the user
 * to switch away from TumorRecorder as the Default Phone App (ROLE_DIALER).
 */
object SystemCallSettingsNavigator {

    private const val TAG = "TumorRecorder_CallSet"
    internal const val ACTION_SHOW_CALL_SETTINGS = TelecomManager.ACTION_SHOW_CALL_SETTINGS
    internal const val ACTION_CHANGE_PHONE_ACCOUNTS = TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS
    internal const val ACTION_LEGACY_CALL_SETTINGS = "android.settings.CALL_SETTINGS"

    // System telephony packages hosting carrier supplementary services (never blocked by ROLE_DIALER).
    internal val PREFERRED_SYSTEM_TELEPHONY_PACKAGES = listOf(
        "com.samsung.android.app.telephonyui",
        "com.android.phone"
    )

    /**
     * Opens the system Call Settings screen (來電轉接 / 插播 / 補充服務) with multi-OEM fallbacks.
     */
    fun openCallForwardingAndCallSettings(context: Context) {
        val preferPhoneAccountsFirst = shouldPreferPhoneAccountsOnAosp(context)
        val preferredShow = findPreferredSystemComponent(context, ACTION_SHOW_CALL_SETTINGS)
        val preferredAccounts = findPreferredSystemComponent(context, ACTION_CHANGE_PHONE_ACCOUNTS)

        val candidates = buildCallSettingsTargets(
            preferredShowPkg = preferredShow?.first,
            preferredShowCls = preferredShow?.second,
            preferredAccountsPkg = preferredAccounts?.first,
            preferredAccountsCls = preferredAccounts?.second,
            preferPhoneAccountsFirst = preferPhoneAccountsFirst
        ).map { it.toIntent() }

        if (launchFirstWorkingIntent(context, candidates)) {
            return
        }

        Toast.makeText(
            context,
            "此機型未開放直接跳轉通話設定，已為您開啟行動網路設定",
            Toast.LENGTH_LONG
        ).show()

        launchFirstWorkingIntent(
            context,
            listOf(
                Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
                Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
                Intent(Settings.ACTION_WIRELESS_SETTINGS)
            )
        )
    }

    /**
     * Opens the Calling Accounts / Dual-SIM Call Settings picker (通話帳戶 / 雙卡選擇),
     * falling back to general Call Settings if the ROM merges them into one screen.
     */
    fun openPhoneAccountSettings(context: Context) {
        val preferredShow = findPreferredSystemComponent(context, ACTION_SHOW_CALL_SETTINGS)
        val preferredAccounts = findPreferredSystemComponent(context, ACTION_CHANGE_PHONE_ACCOUNTS)

        val candidates = buildCallSettingsTargets(
            preferredShowPkg = preferredShow?.first,
            preferredShowCls = preferredShow?.second,
            preferredAccountsPkg = preferredAccounts?.first,
            preferredAccountsCls = preferredAccounts?.second,
            preferPhoneAccountsFirst = true
        ).map { it.toIntent() }

        if (!launchFirstWorkingIntent(context, candidates)) {
            Toast.makeText(
                context,
                "無法開啟 SIM 通話帳戶設定",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    internal fun buildCallSettingsTargets(
        preferredShowPkg: String? = null,
        preferredShowCls: String? = null,
        preferredAccountsPkg: String? = null,
        preferredAccountsCls: String? = null,
        preferPhoneAccountsFirst: Boolean = false
    ): List<CallSettingsTarget> {
        val phoneAccountsGroup = buildList {
            if (!preferredAccountsPkg.isNullOrBlank() && !preferredAccountsCls.isNullOrBlank()) {
                add(
                    CallSettingsTarget(
                        action = ACTION_CHANGE_PHONE_ACCOUNTS,
                        packageName = preferredAccountsPkg,
                        className = preferredAccountsCls
                    )
                )
            }
            add(CallSettingsTarget(action = ACTION_CHANGE_PHONE_ACCOUNTS))
            add(
                CallSettingsTarget(
                    packageName = "com.android.phone",
                    className = "com.android.phone.settings.PhoneAccountSettingsActivity"
                )
            )
        }

        val showCallSettingsGroup = buildList {
            if (!preferredShowPkg.isNullOrBlank() && !preferredShowCls.isNullOrBlank()) {
                add(
                    CallSettingsTarget(
                        action = ACTION_SHOW_CALL_SETTINGS,
                        packageName = preferredShowPkg,
                        className = preferredShowCls
                    )
                )
            }
            add(CallSettingsTarget(action = ACTION_SHOW_CALL_SETTINGS))
            add(CallSettingsTarget(action = ACTION_LEGACY_CALL_SETTINGS))
            // Samsung One UI Call Settings & Supplementary Services
            add(
                CallSettingsTarget(
                    packageName = "com.samsung.android.app.telephonyui",
                    className = "com.samsung.android.app.telephonyui.callsettings.ui.CallSettingsActivity"
                )
            )
            add(
                CallSettingsTarget(
                    packageName = "com.samsung.android.app.telephonyui",
                    className = "com.samsung.android.app.telephonyui.callsettings.ui.SupplementaryServicesActivity"
                )
            )
            // AOSP / Pixel / ASUS / Sony / Xiaomi Telephony Call Settings
            add(
                CallSettingsTarget(
                    packageName = "com.android.phone",
                    className = "com.android.phone.CallFeaturesSetting"
                )
            )
            add(
                CallSettingsTarget(
                    packageName = "com.android.phone",
                    className = "com.android.phone.settings.MiuiCallFeaturesSetting"
                )
            )
            add(
                CallSettingsTarget(
                    packageName = "com.android.phone",
                    className = "com.android.phone.GsmUmtsCallForwardOptions"
                )
            )
        }

        return if (preferPhoneAccountsFirst) {
            phoneAccountsGroup + showCallSettingsGroup
        } else {
            showCallSettingsGroup + phoneAccountsGroup
        }
    }

    /**
     * On AOSP Telephony (`com.android.phone.CallFeaturesSetting`), launching without a default voice
     * subscription (e.g. Dual-SIM set to "Ask every time / 每次詢問") causes `CallFeaturesSetting`
     * to finish immediately. Routing to `ACTION_CHANGE_PHONE_ACCOUNTS` ("通話帳戶") first lets the
     * user pick SIM 1 or SIM 2 and open its Call Forwarding settings cleanly.
     */
    private fun shouldPreferPhoneAccountsOnAosp(context: Context): Boolean {
        val defaultVoiceSubId = SubscriptionManager.getDefaultVoiceSubscriptionId()
        if (defaultVoiceSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return false
        }
        val preferred = findPreferredSystemComponent(context, ACTION_SHOW_CALL_SETTINGS)
        return preferred?.second == "com.android.phone.CallFeaturesSetting"
    }

    private fun findPreferredSystemComponent(context: Context, action: String): Pair<String, String>? {
        val matches = runCatching {
            context.packageManager.queryIntentActivities(Intent(action), 0)
        }.getOrDefault(emptyList())

        for (pkg in PREFERRED_SYSTEM_TELEPHONY_PACKAGES) {
            val info = matches.firstOrNull {
                val ai = it.activityInfo
                ai != null &&
                    ai.packageName == pkg &&
                    ai.exported &&
                    ai.permission.isNullOrEmpty()
            }?.activityInfo
            if (info != null) {
                return info.packageName to info.name
            }
        }
        return null
    }

    private fun launchFirstWorkingIntent(context: Context, intents: List<Intent>): Boolean {
        val needsNewTask = context !is Activity
        for (candidate in intents) {
            val prepared = Intent(candidate).apply {
                if (needsNewTask) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val launched = runCatching {
                context.startActivity(prepared)
                true
            }.getOrElse { e ->
                Log.d(TAG, "Candidate intent skipped ($prepared): ${e.javaClass.simpleName}: ${e.message}")
                false
            }
            if (launched) {
                Log.i(TAG, "Opened system call settings via: $prepared")
                return true
            }
        }
        return false
    }
}
