package com.pawmiaw.business

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

//
//  Apple and Google, as in the family app: each gives a signed token that the server checks
//  (iOS SocialSignIn.swift; Apple's web page is in AppleSignIn.kt). Each needs this app's own
//  setup before it works (PORTING.md, "Apple and Google"). Until then its button isn't in a
//  release build; a debug build shows it and says it isn't set up.
//

object SocialSignIn {
    val appleReady: Boolean get() = appleReady(BuildConfig.APPLE_SERVICES_ID, AppleSignIn.callbackURL)
    val googleReady: Boolean get() = googleReady(BuildConfig.GOOGLE_SERVER_CLIENT_ID, BuildConfig.GOOGLE_ANDROID_CLIENT)

    /** Apple sends its answer only to an https address (never the local backend). */
    fun appleReady(servicesId: String, callback: String): Boolean = servicesId.isNotBlank() && callback.startsWith("https://")

    /** The server's client isn't enough: Google also needs an Android client with this app's package and signing key. */
    fun googleReady(serverClientId: String, androidClient: String): Boolean =
        serverClientId.length > GOOGLE_CLIENT.length && serverClientId.endsWith(GOOGLE_CLIENT) && androidClient == "YES"

    fun shows(ready: Boolean, debug: Boolean = BuildConfig.DEBUG): Boolean = debug || ready

    /** Whether there is any button to show. */
    val any: Boolean get() = shows(appleReady) || shows(googleReady)

    private const val GOOGLE_CLIENT = ".apps.googleusercontent.com"

    /**
     * Google's token; null when the person closed its sheet. No nonce, as in the family app:
     * nothing comes back through a link, and the server doesn't compare Google's.
     */
    suspend fun google(activity: Activity): String? {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_SERVER_CLIENT_ID).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (e: GetCredentialCancellationException) {
            return null
        }
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) throw failure
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }

    val failure: APIError get() = APIError(500, L("That sign-in didn't work. Try again."), null, emptyMap())
}

/**
 * "Continue with Apple" and "Continue with Google", the app's buttons in each one's own look
 * (Apple's rules: black or white only, its mark as big as the words).
 */
@Composable
fun AuthSocialButtons(working: SessionStore.SocialProvider?, modifier: Modifier = Modifier, onTap: (SessionStore.SocialProvider) -> Unit) {
    val dark = LocalIsDark.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (SocialSignIn.shows(SocialSignIn.appleReady)) {
            val ink = if (dark) Color.Black else Color.White
            SocialButton(
                L("Continue with Apple"), ink = ink, fill = if (dark) Color.White else Color.Black, edge = Color.Transparent,
                working = working == SessionStore.SocialProvider.apple, onTap = { onTap(SessionStore.SocialProvider.apple) },
            ) {
                Icon(painterResource(R.drawable.apple_logo), contentDescription = null, modifier = Modifier.size(20.dp), tint = ink)
            }
        }
        if (SocialSignIn.shows(SocialSignIn.googleReady)) {
            SocialButton(
                L("Continue with Google"), ink = Theme.inkStrong, fill = Theme.surface, edge = Theme.borderStrong,
                working = working == SessionStore.SocialProvider.google, onTap = { onTap(SessionStore.SocialProvider.google) },
            ) {
                Image(painterResource(R.drawable.google_logo), contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).height(1.dp).background(Theme.borderSoft))
            Text(L("or@divider"), style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkSoft)
            Box(Modifier.weight(1f).height(1.dp).background(Theme.borderSoft))
        }
    }
}

@Composable
private fun SocialButton(title: String, ink: Color, fill: Color, edge: Color, working: Boolean, onTap: () -> Unit, mark: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme.buttonRadius)
    Box(
        Modifier
            .plainButton(label = title, onClick = onTap)
            .fillMaxWidth()
            .height(48.dp)
            .background(fill, shape)
            .border(Theme.borderWidth, edge, shape)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.alpha(if (working) 0f else 1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            mark()
            FittedText(
                title, Modifier.weight(1f, fill = false),
                style = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 17.sp),
                color = ink, minimumScaleFactor = 0.8f,
            )
        }
        if (working) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
    }
}
