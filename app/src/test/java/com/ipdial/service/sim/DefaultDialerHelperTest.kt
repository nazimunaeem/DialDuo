package com.ipdial.service.sim

import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultDialerHelperTest {

    @Test
    fun isRestrictedSettingsLikelyForInstaller_flagsSideloadsOnAndroid13Plus() {
        assertTrue(
            DefaultDialerHelper.isRestrictedSettingsLikelyForInstaller(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isDefaultDialer = false,
                installerPackageName = null
            )
        )
        assertTrue(
            DefaultDialerHelper.isRestrictedSettingsLikelyForInstaller(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                isDefaultDialer = false,
                installerPackageName = "com.google.android.packageinstaller"
            )
        )
    }

    @Test
    fun isRestrictedSettingsLikelyForInstaller_allowsTrustedStoresPreAndroid13AndAlreadyDefault() {
        assertFalse(
            DefaultDialerHelper.isRestrictedSettingsLikelyForInstaller(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isDefaultDialer = false,
                installerPackageName = "com.android.vending"
            )
        )
        assertFalse(
            DefaultDialerHelper.isRestrictedSettingsLikelyForInstaller(
                sdkInt = Build.VERSION_CODES.S_V2,
                isDefaultDialer = false,
                installerPackageName = null
            )
        )
        assertFalse(
            DefaultDialerHelper.isRestrictedSettingsLikelyForInstaller(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                isDefaultDialer = true,
                installerPackageName = null
            )
        )
    }
}
