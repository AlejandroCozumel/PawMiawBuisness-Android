package com.pawmiaw.business

import android.app.Activity
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

//
//  The signed-out screens (iOS SignInView.swift): sign in, a new account, the code its email
//  gets, and a link for a new password. One PawMiaw account serves this app and the family app.
//  What they are made of is in AuthViews.kt; Apple and Google in SocialSignIn.kt.
//

/**
 * What is typed and what is under way. A ViewModel, so choosing a language (which redraws every
 * screen) loses neither. It is only ever in memory: no password, code or token is saved.
 */
class AuthModel : ViewModel() {
    enum class Step { signIn, signUp, verify, forgot, sent }

    private val session get() = SessionStore.shared
    val form = FormState()
    val name = mutableStateOf("")
    val email = mutableStateOf("")
    val password = mutableStateOf("")
    val code = mutableStateOf("")

    var step by mutableStateOf(Step.signIn)
        private set
    var working by mutableStateOf(false)
        private set
    var resending by mutableStateOf(false)
        private set
    var socialWorking by mutableStateOf<SessionStore.SocialProvider?>(null)
        private set
    /** When another code can be asked for (`SystemClock.elapsedRealtime`). */
    var resendAt by mutableLongStateOf(0L)
        private set
    /** A refused sign-in may be an email never confirmed: the server doesn't say which. */
    var refused by mutableStateOf(false)
        private set
    /** Where the code screen goes back to. */
    private var verifyFrom = Step.signUp
    /** On its way to another step, once the password is emptied. */
    private var leaving: Job? = null

    val mail: String get() = email.value.trim().lowercase()

    val canGoBack: Boolean get() = step != Step.signIn

    fun back() {
        if (working) return
        when (step) {
            Step.signIn -> Unit
            Step.signUp, Step.forgot, Step.sent -> go(Step.signIn)
            Step.verify -> go(verifyFrom)
        }
    }

    fun go(next: Step) {
        leaving?.cancel()
        form.errors = emptyMap()
        refused = false
        code.value = ""
        if ((step != Step.signIn && step != Step.signUp) || next == Step.verify || password.value.isEmpty()) {
            step = next
            return
        }
        // Emptied first, then left: a password field that goes away with words in it can be
        // offered to save, even a password just refused. (The code's screen still needs it.)
        password.value = ""
        leaving = viewModelScope.launch {
            delay(60)
            step = next
        }
    }

    private fun clear() {
        listOf(name, email, password, code).forEach { it.value = "" }
        form.errors = emptyMap()
        refused = false
        resendAt = 0
        step = Step.signIn
    }

    // MARK: What they do

    private val emailProblem: String?
        get() = when {
            mail.isEmpty() -> L("Write your email.")
            !Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""").matches(mail) -> L("This email doesn't look right.")
            else -> null
        }

    /** One thing at a time: the button, the keyboard's and the sixth digit all start the same work. */
    private fun run(work: suspend () -> Unit) {
        if (working || leaving?.isActive == true) return
        working = true
        viewModelScope.launch {
            try {
                work()
            } finally {
                working = false
                // Signed in: nothing typed stays for whoever signs in next.
                if (session.user != null) clear()
            }
        }
    }

    fun signIn() {
        if (working) return
        val ok = form.check(listOf(
            "email" to emailProblem,
            "password" to if (password.value.isEmpty()) L("Write your password.") else null,
        ))
        if (!ok) return
        refused = false
        run {
            try {
                session.signIn(mail, password.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? APIError)?.status == 401) {
                    form.errors = mapOf("password" to L("Invalid email or password."))
                    Toast.error(L("Invalid email or password."))
                    refused = true
                } else {
                    form.apply(e, known = mapOf("email" to "email", "password" to "password"))
                }
            }
        }
    }

    fun signIn(with: SessionStore.SocialProvider, activity: Activity) {
        val apple = with == SessionStore.SocialProvider.apple
        if (!(if (apple) SocialSignIn.appleReady else SocialSignIn.googleReady)) {
            Toast.error(if (apple) L("Sign in with Apple isn't set up for this app yet.") else L("Google sign-in isn't set up for this app yet."))
            return
        }
        if (working) return
        form.errors = emptyMap()
        run {
            socialWorking = with
            try {
                if (apple) {
                    AppleSignIn.start(activity)?.let { session.signIn(with, it.token, it.nonce, it.name) }
                } else {
                    SocialSignIn.google(activity)?.let { session.signIn(with, it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never the exception itself: what Google's says isn't ours to show or log.
                Toast.error(e as? APIError ?: SocialSignIn.failure)
            } finally {
                socialWorking = null
            }
        }
    }

    fun signUp() {
        if (working) return
        val typed = name.value.trim()
        val ok = form.check(listOf(
            "name" to if (typed.isEmpty()) L("Write your name.") else null,
            "email" to emailProblem,
            "password" to if (password.value.length < 8) L("Password must be at least 8 characters.") else null,
        ))
        if (!ok) return
        run {
            try {
                session.signUp(typed, mail, password.value)
                verifyFrom = Step.signUp
                resendAt = SystemClock.elapsedRealtime() + 30_000
                go(Step.verify)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is APIError && e.code == "PASSWORD_COMPROMISED") form.check(listOf("password" to e.message))
                // `PASSWORD_CHECK_UNAVAILABLE` (503) too: it names no field, so its sentence is the toast.
                else form.apply(e, known = mapOf("name" to "name", "email" to "email", "password" to "password"))
            }
        }
    }

    fun verify() {
        if (working) return
        if (!form.check(listOf("code" to if (code.value.length == 6) null else L("Enter the 6 digits.")))) return
        run {
            try {
                session.verifyEmail(mail, code.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? APIError)?.code == "INVALID_VERIFICATION_CODE") {
                    code.value = ""
                    form.check(listOf("code" to L("That code isn't right or has expired. Ask for a new one.")))
                } else {
                    Toast.error(e)
                }
                return@run
            }
            try {
                session.signIn(mail, password.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? APIError)?.status == 401) {
                    // Confirmed, but this isn't the account's password (the email had one already).
                    password.value = ""
                    go(Step.signIn)
                    Toast.show(L("Email confirmed. Sign in with your password."))
                } else {
                    // Confirmed; only the sign-in didn't get through.
                    go(Step.signIn)
                    Toast.error(e)
                }
            }
        }
    }

    fun resendCode() {
        viewModelScope.launch { resend() }
    }

    private suspend fun resend(): Boolean {
        if (resending || working) return false
        resending = true
        try {
            session.resendCode(to = mail)
            code.value = ""
            form.clear("code")
            resendAt = SystemClock.elapsedRealtime() + 30_000
            Toast.show(L("If this email is waiting to be confirmed, a new code is on its way."))
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            resendAt = SystemClock.elapsedRealtime() + 60_000
            Toast.error(e)
            return false
        } finally {
            resending = false
        }
    }

    /** From a refused sign-in: a code for an email that was never confirmed. */
    fun confirmEmail() {
        if (!form.check(listOf("email" to emailProblem))) return
        val asked = mail
        viewModelScope.launch {
            // Not if they moved on, or changed the email, while it was sent.
            if (!resend() || working || step != Step.signIn || leaving?.isActive == true || mail != asked) return@launch
            verifyFrom = Step.signIn
            go(Step.verify)
        }
    }

    fun sendLink() {
        if (working) return
        if (!form.check(listOf("email" to emailProblem))) return
        run {
            try {
                session.requestPasswordReset(mail)
                go(Step.sent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                form.apply(e, known = mapOf("email" to "email"))
            }
        }
    }
}

@Composable
fun SignInView(modifier: Modifier = Modifier) {
    val model = viewModel<AuthModel>()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun go(next: AuthModel.Step) {
        focus.clearFocus()
        model.go(next)
    }

    fun back() {
        focus.clearFocus()
        model.back()
    }

    BackHandler(enabled = model.canGoBack) { back() }
    // The keyboard goes away while it works (a wrong code brings it back, AuthCodeField).
    LaunchedEffect(model.working) {
        if (model.working) {
            focus.clearFocus()
            keyboard?.hide()
        }
    }

    Disabled(model.working) {
        FormScroll(form = model.form) {
            AuthScaffold(screen = model.step, back = if (model.canGoBack) ::back else null, modifier = modifier) {
                when (model.step) {
                    AuthModel.Step.signIn -> SignInForm(model, ::go)
                    AuthModel.Step.signUp -> SignUpForm(model, ::go)
                    AuthModel.Step.verify -> VerifyForm(model, ::go)
                    AuthModel.Step.forgot -> ForgotForm(model)
                    AuthModel.Step.sent -> SentNote(model, ::go)
                }
            }
        }
    }
}

// MARK: The screens

/** The keyboard's "next" goes to the field under it. */
@Composable
private fun EmailField(model: AuthModel) {
    val forgot = model.step == AuthModel.Step.forgot
    AuthField(
        label = L("Email"), icon = "mail", kind = AuthFieldKind.email, text = model.email, key = "email", form = model.form,
        prompt = L("name@business.com"), submit = if (forgot) ImeAction.Send else ImeAction.Next,
        onSubmit = if (forgot) model::sendLink else null,
    )
}

@Composable
private fun SignInForm(model: AuthModel, go: (AuthModel.Step) -> Unit) {
    val title = L("Sign in")
    Column(Modifier.fillMaxWidth().semantics { paneTitle = title }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Social(model)
        EmailField(model)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End) {
            AuthField(
                label = L("Password"), icon = "lock-keyhole", kind = AuthFieldKind.password, text = model.password, key = "password",
                form = model.form, submit = ImeAction.Go, onSubmit = { model.signIn() },
            )
            PMButton(L("Forgot your password?"), variant = ButtonVariant.link) { go(AuthModel.Step.forgot) }
        }
        PMButton(title, fullWidth = true, isWorking = model.working) { model.signIn() }
        AnimatedVisibility(visible = model.refused) {
            NoticeCard(tone = NoticeCard.Tone.info, title = L("Haven't confirmed your email yet?"), icon = "mail-check", content = {
                PMButton(L("Send me a code"), variant = ButtonVariant.outline, size = ButtonSize.compact, isWorking = model.resending) { model.confirmEmail() }
            })
        }
        AuthSwitch(text = L("New to PawMiaw?"), action = L("Create account")) { go(AuthModel.Step.signUp) }
        AuthTerms()
    }
}

@Composable
private fun SignUpForm(model: AuthModel, go: (AuthModel.Step) -> Unit) {
    val title = L("Create account")
    Column(Modifier.fillMaxWidth().semantics { paneTitle = title }, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Social(model)
        AuthField(
            label = L("Full name"), icon = "user-round", kind = AuthFieldKind.person, text = model.name, key = "name",
            form = model.form, prompt = L("Your name@placeholder"),
        )
        EmailField(model)
        AuthField(
            label = L("Password"), icon = "lock-keyhole", kind = AuthFieldKind.password, text = model.password, key = "password",
            form = model.form, hint = L("At least 8 characters"), submit = ImeAction.Go, onSubmit = { model.signUp() },
        )
        PMButton(title, fullWidth = true, isWorking = model.working, modifier = Modifier.padding(top = 4.dp)) { model.signUp() }
        AuthTerms()
        AuthSwitch(text = L("Already have an account?"), action = L("Sign in")) { go(AuthModel.Step.signIn) }
    }
}

@Composable
private fun Social(model: AuthModel) {
    if (!SocialSignIn.any) return
    val activity = LocalContext.current.findActivity()
    AuthSocialButtons(working = model.socialWorking) { provider -> if (activity != null) model.signIn(provider, activity) }
}

@Composable
private fun VerifyForm(model: AuthModel, go: (AuthModel.Step) -> Unit) {
    var now by remember(model.resendAt) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(model.resendAt) {
        while (now < model.resendAt) {
            delay(1_000)
            now = SystemClock.elapsedRealtime()
        }
    }
    val left = ((model.resendAt - now + 999) / 1_000).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        AuthTitle(title = L("Check your email"), text = LF("Enter the 6-digit code sent to %@.", model.mail))
        AuthCodeField(code = model.code, form = model.form, onComplete = { model.verify() })
        PMButton(L("Confirm and continue"), fullWidth = true, isWorking = model.working) { model.verify() }
        PMButton(
            if (left > 0) LF("Resend code in %ds", left) else L("Resend code"), variant = ButtonVariant.outline, fullWidth = true,
            isWorking = model.resending, enabled = left <= 0,
        ) { model.resendCode() }
        // The server answers a taken email the same way and sends it no code: the way in is here.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(L("Didn't get it? Check your spam folder."), style = Theme.text(14), color = Theme.inkSoft, textAlign = TextAlign.Center)
            AuthSwitch(text = L("Already have an account?"), action = L("Sign in")) { go(AuthModel.Step.signIn) }
        }
    }
}

@Composable
private fun ForgotForm(model: AuthModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        AuthTitle(title = L("Reset your password"), text = L("We'll email you a link to choose a new one. It works for 1 hour."))
        EmailField(model)
        PMButton(L("Send link"), fullWidth = true, isWorking = model.working) { model.sendLink() }
    }
}

@Composable
private fun SentNote(model: AuthModel, go: (AuthModel.Step) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        AuthTitle(
            title = L("Check your email"),
            text = LF("If %@ has an account, the link to choose a new password is on its way. Check your spam folder too.", model.mail),
        )
        PMButton(L("Back to sign in"), fullWidth = true) { go(AuthModel.Step.signIn) }
        PMButton(L("Use a different email"), variant = ButtonVariant.outline, fullWidth = true) { go(AuthModel.Step.forgot) }
    }
}
