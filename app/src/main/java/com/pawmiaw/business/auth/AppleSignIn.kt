package com.pawmiaw.business

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

//
//  Sign in with Apple. iOS has Apple's own sheet; Android has only Apple's web page, as in the
//  family app: it opens in a Custom Tab, Apple posts its answer to the backend's
//  `/auth/apple/business-android-callback` (this app's own address, never the family's), and
//  that page opens `pawmiawnegocios://auth/apple?…` (`androidAppleCallback`, backend src/index.ts).
//
//  Any app or page can open that link, so it is believed only when it is the answer to the
//  attempt being waited for: its `state`, then the token's own `nonce`. Both are new each time,
//  live only in memory and work once. If Android stops the app while Apple's page is open, they
//  are gone: the answer is ignored and the person starts again.
//

/** Apple's signed token. Not a data class: its words never print a token. */
class AppleAnswer(
    val token: String,
    /** The same hash Apple puts in the token: the server compares the two as they are. */
    val nonce: String,
    val name: String?,
)

/** The backend's link back to this app, read (and told apart from any other link). */
class AppleCallback private constructor(val state: String?, val error: String?, val token: String?, val name: String?) {
    companion object {
        /** Exactly what `androidAppleCallback` opens for this app. */
        const val ADDRESS = "pawmiawnegocios://auth/apple"

        /** Null when it isn't this link. One that can't be read has no state, so it answers nothing. */
        fun parse(link: String?): AppleCallback? {
            val page = link?.substringBefore('#') ?: return null
            if (page.substringBefore('?') != ADDRESS) return null
            val fields = fields(page.substringAfter('?', "")) ?: emptyMap()
            return AppleCallback(fields["state"].nonEmpty, fields["error"].nonEmpty, fields["id_token"].nonEmpty, fields["name"].nonEmpty)
        }

        /** The query as the backend's `URLSearchParams` writes it; null when it is broken or says a thing twice. */
        private fun fields(query: String): Map<String, String>? {
            val found = HashMap<String, String>()
            for (pair in query.split('&').filter { it.isNotEmpty() }) {
                val (name, value) = try {
                    URLDecoder.decode(pair.substringBefore('='), "UTF-8") to URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                } catch (e: IllegalArgumentException) {
                    return null
                }
                if (found.put(name, value) != null) return null
            }
            return found
        }
    }
}

/** The one attempt being waited for, and what may answer it. */
class AppleAttempts {
    sealed class Outcome {
        class Signed(val answer: AppleAnswer) : Outcome()
        data object Cancelled : Outcome()
        data object Failed : Outcome()
    }

    class Attempt {
        val state: String = fresh()
        val nonce: String = MessageDigest.getInstance("SHA-256").digest(fresh().toByteArray()).joinToString("") { "%02x".format(it) }
        val outcome = CompletableDeferred<Outcome>()
    }

    private var waiting: Attempt? = null
    /** Whether the app was left since the attempt began. */
    private var left = false

    /** A new attempt; one still waiting ends. */
    @Synchronized
    fun begin(): Attempt {
        waiting?.let { end(it) }
        left = false
        return Attempt().also { waiting = it }
    }

    /** Ends that attempt: nothing that comes later answers it. */
    @Synchronized
    fun end(attempt: Attempt) {
        if (waiting === attempt) waiting = null
        attempt.outcome.complete(Outcome.Cancelled)
    }

    /** One that answers no attempt (none waiting, already used, an earlier one's, made up) changes nothing. */
    @Synchronized
    fun receive(callback: AppleCallback) {
        val attempt = waiting ?: return
        if (!same(callback.state, attempt.state)) return
        // Used, whatever it says.
        waiting = null
        val token = callback.token
        attempt.outcome.complete(
            when {
                callback.error == "user_cancelled_authorize" -> Outcome.Cancelled
                callback.error != null || token == null || !same(nonce(token), attempt.nonce) -> Outcome.Failed
                else -> Outcome.Signed(AppleAnswer(token, attempt.nonce, callback.name))
            }
        )
    }

    @Synchronized
    fun appPaused() {
        if (waiting != null) left = true
    }

    /** Back in the app with no answer: the person closed Apple's page. */
    @Synchronized
    fun appResumed() {
        if (left) waiting?.let { end(it) }
        left = false
    }

    companion object {
        private val random = SecureRandom()

        private fun fresh(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { random.nextBytes(it) })

        private fun same(a: String?, b: String): Boolean = a != null && MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

        /** The nonce the token says it was made for. The server checks the token itself. */
        fun nonce(token: String): String? = runCatching {
            val parts = token.split('.')
            if (parts.size != 3) return null
            Json.parseToJsonElement(Base64.getUrlDecoder().decode(parts[1]).toString(Charsets.UTF_8))["nonce"].string
        }.getOrNull()
    }
}

object AppleSignIn {
    private val attempts = AppleAttempts()
    private const val TIME_LIMIT = 10 * 60 * 1000L

    /** A Return URL of the Services ID in Apple's console. */
    val callbackURL: String get() = APIConfig.baseURL.removeSuffix("/") + "/auth/apple/business-android-callback"

    /** Null when the person closed Apple's page. */
    suspend fun start(activity: Activity): AppleAnswer? {
        val attempt = attempts.begin()
        try {
            val page = authorizeURL(BuildConfig.APPLE_SERVICES_ID, callbackURL, attempt.state, attempt.nonce)
            try {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activity, Uri.parse(page))
            } catch (e: ActivityNotFoundException) {
                throw SocialSignIn.failure
            }
            return when (val outcome = withTimeoutOrNull(TIME_LIMIT) { attempt.outcome.await() }) {
                is AppleAttempts.Outcome.Signed -> outcome.answer
                AppleAttempts.Outcome.Failed -> throw SocialSignIn.failure
                AppleAttempts.Outcome.Cancelled, null -> null
            }
        } finally {
            attempts.end(attempt)
        }
    }

    /** A link that opened the app. True when it is Apple's answer, believed or not: no one else reads it. */
    fun handle(link: String?): Boolean {
        val callback = AppleCallback.parse(link) ?: return false
        attempts.receive(callback)
        return true
    }

    fun appPaused() = attempts.appPaused()
    fun appResumed() = attempts.appResumed()

    fun authorizeURL(servicesId: String, callback: String, state: String, nonce: String): String =
        "https://appleid.apple.com/auth/authorize?" + listOf(
            "client_id" to servicesId,
            "redirect_uri" to callback,
            "response_type" to "code id_token",
            "response_mode" to "form_post",
            "scope" to "name email",
            "nonce" to nonce,
            "state" to state,
        ).joinToString("&") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8").replace("+", "%20") }
}
