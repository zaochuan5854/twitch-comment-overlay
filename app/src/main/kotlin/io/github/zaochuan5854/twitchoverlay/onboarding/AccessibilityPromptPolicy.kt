package io.github.zaochuan5854.twitchoverlay.onboarding

/**
 * 互換モード (アクセシビリティ) の初回説明と制限付き設定ガイドの判定 (純粋なロジック)。
 */
internal object AccessibilityPromptPolicy {
    /** Android 13。 */
    const val RESTRICTED_SETTINGS_API = 33

    /**
     * オーバーレイ開始前に初回説明を出すか。
     *
     * 一度も出しておらず、かつアクセシビリティサービスがまだ有効でないときだけ出す。
     * すでにユーザーが自分で有効にしているなら説明は不要。
     */
    fun shouldShowPrompt(
        promptAlreadyShown: Boolean,
        accessibilityServiceEnabled: Boolean,
    ): Boolean = !promptAlreadyShown && !accessibilityServiceEnabled

    /**
     * Android 13 以降で、ストア以外からインストールされたアプリに「制限付き設定を許可」の
     * 手順を先に案内する必要があるか。
     *
     * インストーラが分からない場合も安全側に倒して案内する。
     */
    fun needsRestrictedSettingsGuide(sdkInt: Int, installerPackageName: String?): Boolean =
        sdkInt >= RESTRICTED_SETTINGS_API && !isStoreInstaller(installerPackageName)

    /** [installerPackageName] が既知のアプリストアか。null や空、ADB などは false。 */
    fun isStoreInstaller(installerPackageName: String?): Boolean {
        if (installerPackageName.isNullOrBlank()) return false
        return installerPackageName in STORE_INSTALLERS
    }

    private val STORE_INSTALLERS = setOf(
        "com.android.vending", // Google Play
        "com.sec.android.app.samsungapps", // Galaxy Store
        "com.amazon.venezia", // Amazon Appstore
        "com.huawei.appmarket", // AppGallery
        "com.xiaomi.mipicks", // GetApps
    )
}
