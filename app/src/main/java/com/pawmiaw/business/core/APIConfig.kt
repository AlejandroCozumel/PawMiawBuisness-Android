package com.pawmiaw.business

import android.net.Uri
import android.os.Build

/**
 * The backend's address (iOS APIConfig): the same backend the family app and the
 * web use. Debug builds talk to the local backend (BuildConfig.API_BASE_URL),
 * release builds to the live API.
 */
object APIConfig {
    /** Backend API base, including the `/api` suffix. A debug launch may override it. */
    val baseURL: String
        get() = DebugLaunch.apiBaseUrl ?: BuildConfig.API_BASE_URL

    /** Scheme + host (drops `/api`): resolves relative asset paths such as pet photos. */
    val origin: String get() = baseURL.removeSuffix("/").removeSuffix("/api")

    /** The web app, for what this app sends people to (the plan, a public page). */
    val webOrigin: String get() = DebugLaunch.webOrigin ?: BuildConfig.WEB_ORIGIN

    /** A path on the web app ("provider/billing" → https://pawmiaw.com/provider/billing). */
    fun webURL(path: String): Uri = Uri.parse(webOrigin.removeSuffix("/") + "/" + path.removePrefix("/"))

    /** A photo or file path from the API, absolute or relative to the origin. */
    fun assetURL(value: String?): String? {
        if (value.isNullOrEmpty()) return null
        if (value.startsWith("http")) return value
        return origin + "/" + value.removePrefix("/")
    }

    val userAgent: String by lazy {
        "PawMiawNegocios-Android/${BuildConfig.VERSION_NAME} (${Build.MODEL}; Android ${Build.VERSION.RELEASE})"
    }
}

/**
 * Debug-only launch overrides (iOS: environment variables for a design review):
 * `adb shell am start -n com.pawmiaw.business/.MainActivity -e PAWMIAW_DEBUG_SESSION_TOKEN … -e PAWMIAW_DEBUG_SECTION schedule`.
 * Release builds ignore them.
 */
object DebugLaunch {
    var sessionToken: String? = null
    var section: String? = null
    var apiBaseUrl: String? = null
    var webOrigin: String? = null
    var planLimit: String? = null

    fun read(extras: android.os.Bundle?) {
        if (!BuildConfig.DEBUG || extras == null) return
        extras.getString("PAWMIAW_DEBUG_THEME")?.takeIf { it == "dark" || it == "light" }?.let { ThemeChoice.set(it) }
        AppLanguage.from(extras.getString("PAWMIAW_DEBUG_LANGUAGE"))?.let { LocalizationManager.setLanguage(it) }
        extras.getString("PAWMIAW_DEBUG_SESSION_TOKEN")?.takeIf { it.isNotBlank() }?.let { sessionToken = it }
        extras.getString("PAWMIAW_DEBUG_SECTION")?.takeIf { it.isNotBlank() }?.let { section = it }
        // Opens a plan-limit sheet over the page (`seat_limit_reached`, `storage_limit_reached`…).
        extras.getString("PAWMIAW_DEBUG_PLAN_LIMIT")?.takeIf { it in PlanLimit.codes }?.let { planLimit = it }
        extras.getString("PAWMIAW_API_BASE_URL")?.takeIf { it.isNotBlank() }?.let { apiBaseUrl = it }
        extras.getString("PAWMIAW_WEB_ORIGIN")?.takeIf { value ->
            val uri = Uri.parse(value)
            uri.scheme in listOf("http", "https") && !uri.host.isNullOrEmpty()
        }?.let { webOrigin = it }
    }
}
