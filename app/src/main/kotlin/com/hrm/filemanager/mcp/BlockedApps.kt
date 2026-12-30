package com.hrm.filemanager.mcp

/** Decides which apps agents may neither see nor touch. */
object BlockedApps {

    const val SYSTEM_UI = "com.android.systemui"

    /**
     * Blocked whatever the user chooses, because an agent could use them to give itself more rights:
     * this app itself, the system settings (accessibility), and the system UI, which shows the
     * screen-capture question, the lock screen and our own "allow this?" notification.
     */
    private val ALWAYS = listOf(
        "com.hrm.filemanager", SYSTEM_UI, "com.android.settings", "com.samsung.accessibility", "com.samsung.android.app.settings"
    )

    /** Installing apps, granting permissions, phone security. Blocked until the user allows them. */
    private val SYSTEM = setOf(
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.miui.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.miui.securitycenter", "com.miui.securityadd", "com.coloros.safecenter", "com.oplus.safecenter",
        "com.huawei.systemmanager", "com.samsung.android.sm", "com.samsung.knox.securefolder", "com.vivo.permissionmanager"
    )

    /** Well-known apps whose names do not give them away. */
    private val KNOWN = setOf(
        // Password managers and sign-in codes
        "com.x8bit.bitwarden", "com.agilebits.onepassword", "com.dashlane", "com.callpod.android_apps.keeper",
        "com.siber.roboform", "com.authy.authy", "com.beemdevelopment.aegis", "com.duosecurity.duomobile", "com.okta.android.auth",
        // Money
        "com.paypal.android.p2pmobile", "net.one97.paytm", "com.phonepe.app", "in.org.npci.upiapp",
        "com.google.android.apps.nbu.paisa.user", "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
        "com.revolut.revolut", "de.number26.android", "com.transferwise.android", "com.venmo", "com.squareup.cash",
        "com.zellepay.zelle", "com.coinbase.android", "com.binance.dev", "com.robinhood.android", "com.zerodha.kite3",
        "io.metamask", "com.dreamplug.androidapp", "com.mobikwik_new", "com.klarna.app"
    )

    private val PACKAGE_HINT = Regex("""bank|wallet|keepass|lastpass|onepassword|proton\.android\.pass|authenticator|\.upi|packageinstaller|permissioncontroller|credentialmanager|samsungpass""")
    /** Settings apps of other makers, such as com.android.tv.settings. */
    private val SETTINGS = Regex("""\.settings(\.|$)""")
    private val LABEL_HINT = Regex("""\b(banking|bhim|upi|wallet|authenticator|passwords?|passwort|keepass)\b|bank\b""", RegexOption.IGNORE_CASE)

    fun isAlwaysBlocked(packageName: String): Boolean = ALWAYS.any { packageName == it || packageName.startsWith("$it.") } || SETTINGS.containsMatchIn(packageName)

    /** True when an app looks like banking, a password manager or phone security. This is a guess, not a promise. */
    fun isBlockedByDefault(packageName: String, label: String): Boolean =
        packageName in SYSTEM || packageName in KNOWN ||
            PACKAGE_HINT.containsMatchIn(packageName.lowercase()) || LABEL_HINT.containsMatchIn(label)
}
