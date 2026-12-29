package com.pawmiaw.business

import com.pawmiaw.business.services.SvcDeviceStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

//
//  Who is signed in (iOS Session.swift). The backend's Bearer token (Better Auth's signed
//  session cookie value, captured at sign-in and kept percent-encoded: the bearer plugin
//  decodes it itself) is stored privately and sent on every request.
//

@Serializable
data class AuthUser(
    val id: String,
    val email: String,
    val name: String,
    val emailVerified: Boolean? = null,
    val image: String? = null,
    val preferredLanguage: String? = null,
)

@Serializable private data class SignInBody(val user: AuthUser)
@Serializable private data class ValidateBody(val valid: Boolean = false, val user: AuthUser? = null)

/** The token, readable from anywhere (the API client signs requests with it). */
object SessionToken {
    private const val KEY = "pawmiaw_negocios_session"
    private var cached: String? = null
    private var loaded = false

    val current: String?
        get() {
            // A local design review signs in with a session made for it, without touching the stored one.
            DebugLaunch.sessionToken?.let { return it }
            if (!loaded) { cached = AppContext.defaults.getString(KEY, null); loaded = true }
            return cached
        }

    fun store(token: String?) {
        cached = token; loaded = true
        AppContext.defaults.edit().apply { if (token == null) remove(KEY) else putString(KEY, token) }.apply()
    }
}

class SessionStore private constructor() {
    sealed class Phase {
        data object checking : Phase()
        data object signedOut : Phase()
        data class signedIn(val user: AuthUser) : Phase()
    }

    var phase: Phase by mutableStateOf(Phase.checking)
        private set
    val user: AuthUser? get() = (phase as? Phase.signedIn)?.user

    private val userKey = "pawmiaw_negocios_user"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    companion object {
        val shared by lazy { SessionStore() }
    }

    init {
        val stored = AppContext.defaults.getString(userKey, null)?.let { runCatching { API.json.decodeFromString(AuthUser.serializer(), it) }.getOrNull() }
        phase = when {
            SessionToken.current != null && stored != null -> Phase.signedIn(stored)
            SessionToken.current == null -> Phase.signedOut
            else -> Phase.checking
        }
        scope.launch { AppEvents.sessionMayHaveExpired.collectLatest { revalidate() } }
    }

    suspend fun signIn(email: String, password: String) {
        val (bytes, token) = openSession("/auth/sign-in", mapOf("email" to email, "password" to password, "rememberMe" to true))
        if (token == null) throw noSession()
        val body: SignInBody = API.decode(bytes)
        SessionToken.store(token)
        remember(body.user)
        phase = Phase.signedIn(body.user)
    }

    enum class SocialProvider { apple, google }

    /**
     * Apple's or Google's own proof of who it is, which the server checks: it signs in to the
     * account with that identity (or its verified email), or makes one.
     */
    suspend fun signIn(with: SocialProvider, token: String, nonce: String? = null, name: String? = null) {
        val idToken = mutableMapOf<String, Any?>("token" to token)
        if (nonce != null) idToken["nonce"] = nonce
        val (_, cookie) = openSession("/auth/sign-in/social", mapOf("provider" to with.name, "idToken" to idToken, "requestSignUp" to true))
        // Only the signed session cookie: the `token` in the answer is the bare session id, which
        // the server no longer takes as a bearer (it needs the signature).
        val opened = cookie ?: throw noSession()
        SessionToken.store(opened)
        try {
            val checked: ValidateBody = API.get("/auth/validate-session")
            var user = checked.user?.takeIf { checked.valid } ?: throw noSession()
            // Apple gives the name only the first time: kept when the account has none.
            val first = name.nonEmpty
            if (user.name.nonEmpty == null && first != null && runCatching { API.send("PATCH", "/users/me", mapOf("name" to first)) }.isSuccess) {
                user = user.copy(name = first)
            }
            remember(user)
            phase = Phase.signedIn(user)
        } catch (e: Throwable) {
            // Never left half signed in (no account on screen, a session kept), even when the work is cancelled.
            clear()
            throw e
        }
    }

    /**
     * A sign-in request: its answer, and the session. That comes back as Better Auth's signed
     * session cookie; its value (kept as sent, percent-encoded) is what the bearer plugin
     * accepts in `Authorization`.
     */
    private suspend fun openSession(path: String, body: Map<String, Any?>): Pair<ByteArray, String?> {
        val response = API.execute(API.request("POST", path, body = API.jsonBody(body)))
        val bytes = response.body?.bytes() ?: ByteArray(0)
        val status = response.code
        val token = response.headers("Set-Cookie").firstNotNullOfOrNull { header ->
            val pair = header.substringBefore(";")
            if (pair.substringBefore("=").endsWith("better-auth.session_token")) pair.substringAfter("=").takeIf { it.isNotEmpty() } else null
        }
        response.close()
        if (status !in 200..299) throw API.errorFrom(bytes, status)
        return bytes to token
    }

    private fun noSession() = APIError(500, L("The sign-in did not return a session. Try again."), null, emptyMap())

    /**
     * A new PawMiaw account (the family app's too). The answer is the same whether or not the
     * email already has one; a new one gets a six-digit code by email.
     */
    suspend fun signUp(name: String, email: String, password: String) {
        API.send("POST", "/auth/sign-up", mapOf(
            "name" to name, "email" to email, "password" to password,
            "preferredLanguage" to LocalizationManager.currentLanguage.rawValue,
        ))
    }

    suspend fun verifyEmail(email: String, code: String) {
        API.send("POST", "/verify-otp", mapOf("email" to email, "code" to code))
    }

    suspend fun resendCode(to: String) {
        API.send("POST", "/resend-otp", mapOf("email" to to))
    }

    suspend fun requestPasswordReset(email: String) {
        API.send("POST", "/auth/forget-password", mapOf("email" to email, "redirectTo" to APIConfig.webURL("reset-password").toString()))
    }

    /** Checks the stored session once with the server; signs out when it ended. */
    private var revalidatingTask: kotlinx.coroutines.Deferred<Unit>? = null

    suspend fun revalidate() = kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
        val task = revalidatingTask ?: scope.async {
            try { validateCurrent() } finally { revalidatingTask = null }
        }.also { revalidatingTask = it }
        task.await()
    }

    private suspend fun validateCurrent() {
        val token = SessionToken.current
        val wasSignedIn = user != null
        fun expire() {
            clear()
            if (wasSignedIn) Toast.error(L("Your session expired. Please sign in again."))
        }
        if (SessionToken.current == null) { phase = Phase.signedOut; return }
        try {
            val body: ValidateBody = API.get("/auth/validate-session")
            if (SessionToken.current != token) return
            val user = body.user
            if (body.valid && user != null) {
                remember(user)
                phase = Phase.signedIn(user)
            } else {
                expire()
            }
        } catch (e: APIError) {
            if (SessionToken.current != token) return
            if (e.status == 401) expire()
            // Offline: keep the person signed in with what we know.
            else if (phase == Phase.checking) phase = user?.let { Phase.signedIn(it) } ?: Phase.signedOut
        }
    }

    suspend fun signOut() {
        runCatching { API.send("POST", "/auth/sign-out", emptyMap()) }
        clear()
    }

    private fun remember(user: AuthUser) {
        AppContext.defaults.edit().putString(userKey, API.json.encodeToString(AuthUser.serializer(), user)).apply()
        LocalizationManager.syncFromServerPreference(user.preferredLanguage)
    }

    private fun clear() {
        SessionToken.store(null)
        AppContext.defaults.edit().remove(userKey).apply()
        phase = Phase.signedOut
        // Unsent presses and unsaved notes never stay on a shared phone.
        setupPrefs.edit().clear().apply()
        SetupSession.reset()
        SvcDeviceStore.clearAll()
    }
}
