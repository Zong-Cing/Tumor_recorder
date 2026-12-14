package com.tumorrecorder.app

import android.telecom.TelecomManager
import com.tumorrecorder.app.util.SystemCallSettingsNavigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemCallSettingsNavigatorTest {

    @Test
    fun `default ordering prioritizes SHOW_CALL_SETTINGS and includes Samsung and AOSP fallbacks`() {
        val targets = SystemCallSettingsNavigator.buildCallSettingsTargets(
            preferredShowPkg = "com.android.phone",
            preferredShowCls = "com.android.phone.CallFeaturesSetting",
            preferPhoneAccountsFirst = false
        )

        assertEquals(TelecomManager.ACTION_SHOW_CALL_SETTINGS, targets.first().action)
        assertEquals("com.android.phone", targets.first().packageName)
        assertEquals("com.android.phone.CallFeaturesSetting", targets.first().className)

        // Plain implicit SHOW_CALL_SETTINGS follows immediately as fallback
        assertEquals(TelecomManager.ACTION_SHOW_CALL_SETTINGS, targets[1].action)
        assertEquals(null, targets[1].packageName)

        // Includes Samsung One UI telephonyui and AOSP CallFeaturesSetting / GsmUmtsCallForwardOptions
        assertTrue(
            targets.any {
                it.packageName == "com.samsung.android.app.telephonyui" &&
                    it.className == "com.samsung.android.app.telephonyui.callsettings.ui.CallSettingsActivity"
            }
        )
        assertTrue(
            targets.any {
                it.packageName == "com.android.phone" &&
                    it.className == "com.android.phone.GsmUmtsCallForwardOptions"
            }
        )
        assertTrue(
            targets.any { it.action == TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS }
        )
    }

    @Test
    fun `preferPhoneAccountsFirst puts CHANGE_PHONE_ACCOUNTS ahead of SHOW_CALL_SETTINGS for dual-SIM AOSP`() {
        val targets = SystemCallSettingsNavigator.buildCallSettingsTargets(
            preferredAccountsPkg = "com.android.phone",
            preferredAccountsCls = "com.android.phone.settings.PhoneAccountSettingsActivity",
            preferPhoneAccountsFirst = true
        )

        assertEquals(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS, targets.first().action)
        assertEquals("com.android.phone", targets.first().packageName)
        assertEquals(
            "com.android.phone.settings.PhoneAccountSettingsActivity",
            targets.first().className
        )

        val firstPhoneAccountsIdx = targets.indexOfFirst {
            it.action == TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS
        }
        val firstShowCallSettingsIdx = targets.indexOfFirst {
            it.action == TelecomManager.ACTION_SHOW_CALL_SETTINGS
        }
        assertTrue(firstPhoneAccountsIdx in 0 until firstShowCallSettingsIdx)
    }
}
