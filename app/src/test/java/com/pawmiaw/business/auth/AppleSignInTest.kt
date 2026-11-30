package com.pawmiaw.business

import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.util.Base64

/** What may answer "Sign in with Apple": only the attempt being waited for, once. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppleSignInTest {
    private fun token(nonce: String?): String {
        fun part(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        return part("""{"alg":"RS256"}""") + "." + part(if (nonce == null) "{}" else """{"nonce":"$nonce"}""") + ".signature"
    }

    /** As the backend's `URLSearchParams` writes it. */
    private fun link(vararg fields: Pair<String, String>) =
        "pawmiawnegocios://auth/apple?" + fields.joinToString("&") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8") }

    private fun AppleAttempts.receive(link: String) = receive(AppleCallback.parse(link)!!)

    private val AppleAttempts.Attempt.end get() = if (outcome.isCompleted) outcome.getCompleted() else null

    // MARK: The link

    @Test
    fun readsTheBackendsLink() {
        val callback = AppleCallback.parse("pawmiawnegocios://auth/apple?state=s1&id_token=a.b.c&code=x&name=Ana+L%C3%B3pez")!!
        assertEquals("s1", callback.state)
        assertEquals("a.b.c", callback.token)
        assertEquals("Ana López", callback.name)
        assertNull(callback.error)
        assertEquals("user_cancelled_authorize", AppleCallback.parse("pawmiawnegocios://auth/apple?state=s1&error=user_cancelled_authorize")!!.error)
    }

    @Test
    fun anyOtherLinkIsLeftAlone() {
        val others = listOf(
            null, "", "pawmiawnegocios://", "pawmiawnegocios://provider/billing?state=s1", "pawmiawnegocios://auth", "pawmiawnegocios://auth/apple/more?state=s1",
            "pawmiawnegocios://auth/apples?state=s1", "pawmiawnegocios://x@auth/apple?state=s1", "pawmiawnegocios://auth:1/apple?state=s1",
            // The family app's, and the web's.
            "pawmiaw://auth/apple?state=s1&id_token=a.b.c", "https://auth/apple?state=s1&id_token=a.b.c",
        )
        for (link in others) {
            assertNull(link, AppleCallback.parse(link))
            assertFalse(link, AppleSignIn.handle(link))
        }
    }

    @Test
    fun aBrokenOrRepeatedFieldAnswersNothing() {
        for (query in listOf("", "?", "?state=s1&state=s2&id_token=a.b.c", "?state=s1&id_token=a&id_token=b", "?state=s1&id_token=%zz", "?id_token=a.b.c", "#state=s1")) {
            val callback = AppleCallback.parse("pawmiawnegocios://auth/apple$query")
            assertNotNull(query, callback)
            assertNull(query, callback!!.state)
        }
    }

    // MARK: The attempt

    @Test
    fun theRightAnswerSignsIn() {
        val attempts = AppleAttempts()
        val attempt = attempts.begin()
        attempts.receive(link("state" to attempt.state, "id_token" to token(attempt.nonce), "name" to "Ana"))
        val answer = (attempt.end as AppleAttempts.Outcome.Signed).answer
        assertEquals(token(attempt.nonce), answer.token)
        assertEquals(attempt.nonce, answer.nonce)
        assertEquals("Ana", answer.name)
    }

    @Test
    fun everyAttemptIsNew() {
        val made = List(50) { AppleAttempts.Attempt() }
        assertEquals(100, made.flatMap { listOf(it.state, it.nonce) }.toSet().size)
        for (attempt in made) {
            assertTrue(attempt.state, Regex("[A-Za-z0-9_-]{43}").matches(attempt.state))
            assertTrue(attempt.nonce, Regex("[0-9a-f]{64}").matches(attempt.nonce))
        }
    }

    @Test
    fun anotherStateIsIgnoredAndTheRightOneStillWorks() {
        val attempts = AppleAttempts()
        val attempt = attempts.begin()
        attempts.receive(link("state" to "made-up", "id_token" to token(attempt.nonce)))
        attempts.receive(link("state" to "made-up", "error" to "user_cancelled_authorize"))
        attempts.receive(link("id_token" to token(attempt.nonce)))
        assertNull(attempt.end)
        attempts.receive(link("state" to attempt.state, "id_token" to token(attempt.nonce)))
        assertTrue(attempt.end is AppleAttempts.Outcome.Signed)
    }

    @Test
    fun aTokenForAnotherNonceFailsAndUsesTheAttempt() {
        for (wrong in listOf(token("other"), token(null), "not-a-token", "a.b", "a.%%%.c")) {
            val attempts = AppleAttempts()
            val attempt = attempts.begin()
            attempts.receive(link("state" to attempt.state, "id_token" to wrong))
            assertEquals(wrong, AppleAttempts.Outcome.Failed, attempt.end)
            attempts.receive(link("state" to attempt.state, "id_token" to token(attempt.nonce)))
            assertEquals(wrong, AppleAttempts.Outcome.Failed, attempt.end)
        }
    }

    @Test
    fun anAnswerWorksOnce() {
        val attempts = AppleAttempts()
        val first = attempts.begin()
        val answer = link("state" to first.state, "id_token" to token(first.nonce))
        attempts.receive(answer)
        val second = attempts.begin()
        attempts.receive(answer)
        assertTrue(first.end is AppleAttempts.Outcome.Signed)
        assertNull(second.end)
    }

    @Test
    fun anEarlierAttemptsAnswerIsIgnored() {
        val attempts = AppleAttempts()
        val first = attempts.begin()
        val second = attempts.begin()
        assertNotEquals(first.state, second.state)
        assertEquals(AppleAttempts.Outcome.Cancelled, first.end)
        attempts.receive(link("state" to first.state, "id_token" to token(first.nonce)))
        assertNull(second.end)
    }

    @Test
    fun nothingAnswersWithNoAttemptOrAfterItEnds() {
        // What the app does after Android stopped it with Apple's page open.
        val fresh = AppleAttempts()
        fresh.receive(link("state" to "s1", "id_token" to token("n1")))
        val attempt = fresh.begin()
        assertNull(attempt.end)
        fresh.end(attempt)
        fresh.receive(link("state" to attempt.state, "id_token" to token(attempt.nonce)))
        assertEquals(AppleAttempts.Outcome.Cancelled, attempt.end)
        // Apple's answer is taken from the link even when it isn't believed.
        assertTrue(AppleSignIn.handle("pawmiawnegocios://auth/apple?state=s1&id_token=a.b.c"))
    }

    @Test
    fun cancellingIsNotAFailure() {
        val attempts = AppleAttempts()
        val cancelled = attempts.begin()
        attempts.receive(link("state" to cancelled.state, "error" to "user_cancelled_authorize"))
        assertEquals(AppleAttempts.Outcome.Cancelled, cancelled.end)
        val refused = attempts.begin()
        attempts.receive(link("state" to refused.state, "error" to "invalid_request", "id_token" to token(refused.nonce)))
        assertEquals(AppleAttempts.Outcome.Failed, refused.end)
    }

    @Test
    fun comingBackWithNoAnswerCancels() {
        val attempts = AppleAttempts()
        val attempt = attempts.begin()
        // Not left yet.
        attempts.appResumed()
        assertNull(attempt.end)
        attempts.appPaused()
        attempts.appResumed()
        assertEquals(AppleAttempts.Outcome.Cancelled, attempt.end)
    }

    @Test
    fun comingBackWithTheAnswerKeepsIt() {
        val attempts = AppleAttempts()
        val attempt = attempts.begin()
        attempts.appPaused()
        attempts.receive(link("state" to attempt.state, "id_token" to token(attempt.nonce)))
        attempts.appResumed()
        assertTrue(attempt.end is AppleAttempts.Outcome.Signed)
        // Having left for one attempt says nothing about the next.
        attempts.appPaused()
        val next = attempts.begin()
        attempts.appResumed()
        assertNull(next.end)
    }

    @Test
    fun applesPageIsAskedForThisAttempt() {
        val page = AppleSignIn.authorizeURL("com.example.service", "https://api.example.com/api/auth/apple/business-android-callback", "s-1", "n1")
        assertEquals(
            "https://appleid.apple.com/auth/authorize?client_id=com.example.service" +
                "&redirect_uri=https%3A%2F%2Fapi.example.com%2Fapi%2Fauth%2Fapple%2Fbusiness-android-callback" +
                "&response_type=code%20id_token&response_mode=form_post&scope=name%20email&nonce=n1&state=s-1",
            page,
        )
    }
}
