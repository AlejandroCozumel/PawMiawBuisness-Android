package com.pawmiaw.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each button waits for its own setup; a release build shows only those ready. */
class SocialSignInTest {
    private val callback = "https://api.example.com/api/auth/apple/business-android-callback"
    private val google = "123-abc.apps.googleusercontent.com"

    @Test
    fun appleNeedsItsServicesIdAndAnHttpsAddress() {
        assertTrue(SocialSignIn.appleReady("com.example.service", callback))
        assertFalse(SocialSignIn.appleReady("", callback))
        assertFalse(SocialSignIn.appleReady(" ", callback))
        assertFalse(SocialSignIn.appleReady("com.example.service", callback.replace("https", "http")))
    }

    @Test
    fun googleNeedsTheServersClientAndThisAppsOwn() {
        assertTrue(SocialSignIn.googleReady(google, "YES"))
        for (off in listOf("NO", "", "yes", "true")) assertFalse(off, SocialSignIn.googleReady(google, off))
        for (client in listOf("", ".apps.googleusercontent.com", "123-abc")) assertFalse(client, SocialSignIn.googleReady(client, "YES"))
    }

    @Test
    fun aReleaseBuildHidesWhatIsNotReady() {
        assertFalse(SocialSignIn.shows(ready = false, debug = false))
        assertTrue(SocialSignIn.shows(ready = true, debug = false))
        assertTrue(SocialSignIn.shows(ready = false, debug = true))
    }

    @Test
    fun theLegalLinesLinks() {
        assertEquals(
            listOf(
                "Al continuar, aceptas los " to null, "Términos" to "https://x.com/terms",
                " y la " to null, "Privacidad" to "https://x.com/privacy", "." to null,
            ),
            linkedWords("Al continuar, aceptas los [Términos](https://x.com/terms) y la [Privacidad](https://x.com/privacy)."),
        )
        assertEquals(listOf<Pair<String, String?>>("Sin enlaces" to null), linkedWords("Sin enlaces"))
    }
}
