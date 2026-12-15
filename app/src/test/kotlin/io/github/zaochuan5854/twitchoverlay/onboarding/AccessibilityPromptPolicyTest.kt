package io.github.zaochuan5854.twitchoverlay.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityPromptPolicyTest {
    @Test
    fun showsPromptOnceWhenNotShownAndServiceDisabled() {
        assertTrue(
            AccessibilityPromptPolicy.shouldShowPrompt(
                promptAlreadyShown = false,
                accessibilityServiceEnabled = false,
            ),
        )
    }

    @Test
    fun doesNotShowPromptAfterItWasShown() {
        assertFalse(
            AccessibilityPromptPolicy.shouldShowPrompt(
                promptAlreadyShown = true,
                accessibilityServiceEnabled = false,
            ),
        )
        assertFalse(
            AccessibilityPromptPolicy.shouldShowPrompt(
                promptAlreadyShown = true,
                accessibilityServiceEnabled = true,
            ),
        )
    }

    @Test
    fun doesNotShowPromptWhenServiceIsAlreadyEnabled() {
        assertFalse(
            AccessibilityPromptPolicy.shouldShowPrompt(
                promptAlreadyShown = false,
                accessibilityServiceEnabled = true,
            ),
        )
    }

    @Test
    fun restrictedSettingsGuideIsNeededOnAndroid13AndLaterForSideloadedApps() {
        assertTrue(
            AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
                sdkInt = 33,
                installerPackageName = null,
            ),
        )
        assertTrue(
            AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
                sdkInt = 36,
                installerPackageName = "com.android.shell",
            ),
        )
        assertTrue(
            AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
                sdkInt = 36,
                installerPackageName = "com.google.android.packageinstaller",
            ),
        )
    }

    @Test
    fun restrictedSettingsGuideIsNotNeededBeforeAndroid13OrForStores() {
        assertFalse(
            AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
                sdkInt = 32,
                installerPackageName = null,
            ),
        )
        assertFalse(
            AccessibilityPromptPolicy.needsRestrictedSettingsGuide(
                sdkInt = 36,
                installerPackageName = "com.android.vending",
            ),
        )
    }

    @Test
    fun detectsKnownStoreInstallers() {
        assertTrue(AccessibilityPromptPolicy.isStoreInstaller("com.android.vending"))
        assertTrue(AccessibilityPromptPolicy.isStoreInstaller("com.sec.android.app.samsungapps"))
        assertFalse(AccessibilityPromptPolicy.isStoreInstaller(null))
        assertFalse(AccessibilityPromptPolicy.isStoreInstaller(""))
        assertFalse(AccessibilityPromptPolicy.isStoreInstaller("com.android.shell"))
    }
}
