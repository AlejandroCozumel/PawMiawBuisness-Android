package com.pawmiaw.business

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

//
//  What the signed-out screens are made of (iOS AuthViews.swift): the PAW Blue header with the
//  doctor corgi (beside the form on a wide screen), the white sheet over it, the fields, the six
//  boxes of the email code, and what is agreed to.
//

/** The header (or the panel) and the form's sheet. The screens change inside the sheet. */
@Composable
fun AuthScaffold(screen: Any, back: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    // Every step opens on its logo, however far down its button was.
    LaunchedEffect(screen) { scroll.scrollTo(0) }
    BoxWithConstraints(modifier.fillMaxSize().background(Theme.surface)) {
        val form: @Composable () -> Unit = {
            key(screen) {
                val shown = remember { Animatable(0f) }
                LaunchedEffect(Unit) { shown.animateTo(1f, tween(280, easing = EaseInOut)) }
                Box(Modifier.fillMaxWidth().graphicsLayer { alpha = shown.value }) { content() }
            }
        }
        if (maxWidth >= 760.dp) {
            val bars = WindowInsets.systemBars.asPaddingValues()
            val panel = maxWidth * 0.44f
            val short = maxHeight < 700.dp
            val room = maxHeight - bars.calculateTopPadding() - bars.calculateBottomPadding()
            Row(Modifier.fillMaxSize()) {
                AuthPanel(short = short, modifier = Modifier.width(panel).fillMaxHeight())
                Column(
                    Modifier.weight(1f).fillMaxHeight().systemBarsPadding().imePadding().scrollDismissesKeyboard().verticalScroll(scroll)
                        .heightIn(min = room.coerceAtLeast(0.dp)),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.padding(32.dp).widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (back != null) AuthBackButton(tint = Theme.inkStrong, action = back)
                        form()
                    }
                }
            }
            AuthLanguageMenu(tint = Theme.inkStrong, modifier = Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(20.dp))
        } else {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val shapes = Modifier.fillMaxWidth().height(AuthHero.height + top + 60.dp)
            // Blue above, the sheet's own colour below (the navigation bar, the keyboard). Behind
            // the status bar too, so no shape is cut at its edge.
            AuthShapes(shapes)
            Column(Modifier.fillMaxSize().imePadding().scrollDismissesKeyboard().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth()) {
                    AuthHero(Modifier.padding(top = top))
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = top + 4.dp)) {
                        if (back != null) AuthBackButton(tint = Color.White, action = back)
                        Spacer(Modifier.weight(1f))
                        AuthLanguageMenu(tint = Color.White)
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        // The sheet always reaches the bottom of the screen.
                        .heightIn(min = (this@BoxWithConstraints.maxHeight - AuthHero.height - top).coerceAtLeast(0.dp))
                        .background(Theme.surface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp)) { form() }
                }
            }
            // The same header over the status bar: what scrolls up never shows under the clock.
            Box(Modifier.fillMaxWidth().height(top).clipToBounds()) {
                AuthShapes(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).then(shapes))
            }
        }
    }
}

// MARK: - The header

object AuthHero {
    /** The same on every step, so only the sheet changes. */
    val height = 262.dp
}

@Composable
fun AuthHero(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().height(AuthHero.height).padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AuthCorgi(size = 158.dp)
        AuthBrand(height = 42.dp)
    }
}

/**
 * The PawMiaw logo and whose app this is. On blue the logo wears a white edge, like a sticker:
 * its own blue can be read, its colours stay, and the paw in the A is white.
 */
@Composable
fun AuthBrand(height: Dp, alignment: Alignment.Horizontal = Alignment.CenterHorizontally, modifier: Modifier = Modifier) {
    val label = L("PawMiaw Business")
    val logo = painterResource(R.drawable.wordmark)
    Column(
        modifier.clearAndSetSemantics {
            contentDescription = label
            heading()
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = alignment,
    ) {
        // The edge is drawn outside the logo's own frame.
        Canvas(Modifier.size(width = height * (1200f / 235f), height = height)) {
            val white = ColorFilter.tint(Color.White)
            val edge = size.height * 0.07f
            repeat(16) { step ->
                val angle = step / 16.0 * 2 * PI
                translate(cos(angle).toFloat() * edge, sin(angle).toFloat() * edge) {
                    with(logo) { draw(size, colorFilter = white) }
                }
            }
            // The edge doesn't reach the middle of the paw's pad.
            drawCircle(Color.White, radius = size.height * 0.05f, center = Offset(size.width * 0.228f, size.height * 0.56f))
            with(logo) { draw(size) }
        }
        Text(L("Business@brand"), style = Theme.heading(height.value * 0.5f), color = Color.White)
    }
}

/** The app's doctor corgi without its square: the picture's blue fades into the header's. */
@Composable
fun AuthCorgi(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.business_mark),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = fadedSquare(this.size.width.roundToInt())
                onDrawWithContent {
                    drawContent()
                    drawImage(mask, blendMode = BlendMode.DstIn)
                }
            },
    )
}

/** A rounded square with soft edges. Painted in memory, where a blur always works. */
private fun fadedSquare(side: Int): ImageBitmap {
    val bitmap = Bitmap.createBitmap(side.coerceAtLeast(1), side.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val inset = side * 0.035f
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter((side * 0.03f).coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
    }
    android.graphics.Canvas(bitmap).drawRoundRect(inset, inset, side - inset, side - inset, side * 0.3f, side * 0.3f, paint)
    return bitmap.asImageBitmap()
}

/** The doctor corgi's own blues (its picture's corners), so it stands on the header. */
private val sky = listOf(Color(4, 128, 250), Color(1, 92, 232))

/** The brand's pebbles and a paw, faint on the blue. */
@Composable
fun AuthShapes(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.clipToBounds().clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(sky, start = Offset.Zero, end = Offset(size.width, size.height)))
            fun pebble(color: Color, diameter: Dp, x: Float, y: Float) =
                drawCircle(color, radius = diameter.toPx() / 2, center = Offset(size.width * x, size.height * y))
            // White over the blue: a warm colour see-through on it turns grey. The warm ones are solid, and small.
            pebble(Color.White.copy(alpha = 0.08f), 230.dp, 0.03f, 0.12f)
            pebble(Color.White.copy(alpha = 0.07f), 150.dp, 0.99f, 0.7f)
            pebble(Theme.lime, 12.dp, 0.8f, 0.42f)
            pebble(Theme.mango, 8.dp, 0.86f, 0.52f)
            pebble(Theme.aqua, 10.dp, 0.2f, 0.36f)
        }
        Glyph(
            "paw-print", 84.dp, tint = Color.White.copy(alpha = 0.1f),
            modifier = Modifier.offset(x = maxWidth * 0.12f - 42.dp, y = maxHeight * 0.66f - 42.dp).rotate(-20f),
        )
    }
}

/** A wide screen's left side: who it is for and what it does. */
@Composable
private fun AuthPanel(short: Boolean, modifier: Modifier = Modifier) {
    val points = listOf(
        "calendar-days" to L("Your whole day, for the whole team"),
        "stethoscope" to L("Every patient's record in one place"),
        "hand-coins" to L("Charges, stock and the cash register"),
    )
    Box(modifier) {
        AuthShapes(Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 44.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 14.dp else 22.dp, Alignment.CenterVertically),
        ) {
            AuthCorgi(size = if (short) 150.dp else 250.dp)
            AuthBrand(height = if (short) 42.dp else 56.dp, alignment = Alignment.Start)
            if (!short) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    points.forEach { (icon, text) ->
                        Row(
                            Modifier.semantics(mergeDescendants = true) {},
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(40.dp).background(Color.White.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                                Glyph(icon, 20.dp, tint = Color.White)
                            }
                            Text(text, style = Theme.text(17, FontWeight.SemiBold), color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthBackButton(tint: Color, action: () -> Unit) {
    Box(
        Modifier.size(44.dp).plainButton(label = L("Back"), onClick = action).background(tint.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph("arrow-left", 20.dp, tint = tint)
    }
}

/** Spanish or English before there is an account to say it. */
@Composable
private fun AuthLanguageMenu(tint: Color, modifier: Modifier = Modifier) {
    val current = LocalizationManager.currentLanguage
    AppMenu(
        modifier = modifier,
        accessibilityLabel = "${L("Language")}: ${current.displayName}",
        label = {
            Row(
                Modifier.height(44.dp).background(tint.copy(alpha = 0.14f), CapsuleShape).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph("globe", 16.dp, tint = tint)
                Text(current.rawValue.uppercase(), style = Theme.text(14, FontWeight.Bold), color = tint)
            }
        },
    ) {
        AppLanguage.entries.forEach { language ->
            item(language.displayName, checked = language == current) { LocalizationManager.setLanguage(language) }
        }
    }
}

// MARK: - The form's parts

@Composable
fun AuthTitle(title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = Theme.heading(28), color = Theme.inkStrong)
        if (text != null) Text(text, style = Theme.text(16), color = Theme.inkSoft)
    }
}

/** iOS `AuthField.Kind` (its `name` is `person` here: a Kotlin enum already has a `name`). */
enum class AuthFieldKind { person, email, password }

/**
 * A field with its icon; a password can be shown. One field either way: only how its text is
 * drawn changes, so the words, the cursor and the keyboard stay. Hidden, it is Compose's own
 * `PasswordVisualTransformation` (`secure`), which marks the field a password and gives anything
 * that reads the screen only the dots.
 */
@Composable
fun AuthField(
    label: String,
    icon: String,
    kind: AuthFieldKind,
    text: MutableState<String>,
    key: String,
    form: FormState,
    prompt: String = "",
    hint: String? = null,
    submit: ImeAction = ImeAction.Next,
    /** None: the keyboard's "next" goes to the next field. */
    onSubmit: (() -> Unit)? = null,
) {
    var shown by remember { mutableStateOf(false) }
    val isPassword = kind == AuthFieldKind.password
    val requester = remember { FocusRequester() }
    // Every sign-in and sign-up field is needed: the name above the box carries the red *.
    FormField(label = label, key = key, hint = hint, form = form, required = true) {
        FieldChrome(
            invalid = form.error(key) != null,
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { runCatching { requester.requestFocus() } } },
        ) {
            Glyph(icon, 18.dp, tint = Theme.inkSoft)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f).heightIn(min = 36.dp), contentAlignment = Alignment.CenterStart) {
                PlainTextField(
                    text,
                    prompt,
                    Modifier.fillMaxWidth().semantics { contentDescription = label },
                    // The same keyboard shown or hidden: another one would close and open it.
                    keyboard = when (kind) {
                        AuthFieldKind.person -> KeyboardType.Text
                        AuthFieldKind.email -> KeyboardType.Email
                        AuthFieldKind.password -> KeyboardType.Password
                    },
                    capitalization = if (kind == AuthFieldKind.person) KeyboardCapitalization.Words else KeyboardCapitalization.None,
                    autocorrect = false,
                    secure = isPassword && !shown,
                    imeAction = submit,
                    focusRequester = requester,
                    onSubmit = onSubmit,
                    onChange = { form.clear(key) },
                )
            }
            if (isPassword) {
                Box(
                    Modifier
                        .offset(x = 12.dp)
                        .size(width = 44.dp, height = 36.dp)
                        .plainButton(label = if (shown) L("Hide password") else L("Show password")) { shown = !shown },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(if (shown) "eye-off" else "eye", 18.dp, tint = Theme.inkSoft)
                }
            }
        }
    }
}

/**
 * The email's six digits, one box each, over one real field (so the code can be pasted, and
 * TalkBack reads a single field).
 */
@Composable
fun AuthCodeField(code: MutableState<String>, form: FormState, modifier: Modifier = Modifier, onComplete: () -> Unit) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val isEnabled = LocalIsEnabled.current
    val error = form.error("code")
    var focused by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    val label = L("Six-digit email code")

    // Open when the step does. A wrong code empties the boxes: ready for the next one once the
    // check is over. After anything else (a right code, no connection) it stays closed.
    LaunchedEffect(isEnabled) {
        if (!isEnabled || (opened && form.error("code") == null)) return@LaunchedEffect
        // The field can take focus again only once it is drawn enabled.
        withFrameNanos { }
        if (runCatching { requester.requestFocus() }.isSuccess) {
            opened = true
            keyboard?.show()
        }
    }

    Column(modifier.fillMaxWidth().formScrollTarget("code", form), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(6) { index ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        CodeBox(code.value.getOrNull(index), current = focused && index == minOf(code.value.length, 5), invalid = error != null)
                    }
                }
            }
            CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent)) {
                BasicTextField(
                    // Always typed at the end, wherever it is tapped.
                    value = TextFieldValue(code.value, TextRange(code.value.length)),
                    onValueChange = { typed ->
                        val digits = typed.text.filter { it in '0'..'9' }.take(6)
                        if (digits != code.value) {
                            code.value = digits
                            form.clear("code")
                            if (digits.length == 6) onComplete()
                        }
                    },
                    modifier = Modifier
                        .matchParentSize()
                        .focusRequester(requester)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = label },
                    enabled = isEnabled,
                    textStyle = TextStyle(color = Color.Transparent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    singleLine = true,
                    cursorBrush = SolidColor(Color.Transparent),
                )
            }
        }
        if (error != null) Text(error, style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
    }
}

@Composable
private fun CodeBox(digit: Char?, current: Boolean, invalid: Boolean) {
    val shape = RoundedCornerShape(16.dp)
    val edge by animateColorAsState(
        if (invalid) Theme.coral else if (current) Theme.blue else Theme.borderSoft, tween(150, easing = EaseOut), label = "edge",
    )
    Box(
        Modifier
            .widthIn(max = 60.dp)
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(Theme.inputFill, shape)
            .border(if (current || invalid) 2.dp else 1.dp, edge, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(digit?.toString() ?: "", style = Theme.heading(26), color = Theme.inkStrong)
    }
}

/** "New here? Create your account": the way to the other screen. */
@Composable
fun AuthSwitch(text: String, action: String, modifier: Modifier = Modifier, onTap: () -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f, fill = false), style = Theme.text(15), color = Theme.inkSoft)
        PMButton(action, variant = ButtonVariant.link, action = onTap)
    }
}

/**
 * What is agreed to, in one line (owner, 29 Nov 2026): the age and the news emails are in the
 * documents it links to.
 */
@Composable
fun AuthTerms(modifier: Modifier = Modifier) {
    val sentence = LF(
        "By continuing, you accept the [Terms](%@) and [Privacy](%@).",
        APIConfig.webURL("terms").toString(), APIConfig.webURL("privacy").toString(),
    )
    val link = TextLinkStyles(SpanStyle(color = Theme.blueText))
    Text(
        buildAnnotatedString {
            for ((words, url) in linkedWords(sentence)) {
                if (url == null) append(words) else withLink(LinkAnnotation.Url(url, link)) { append(words) }
            }
        },
        modifier.fillMaxWidth(),
        style = Theme.text(12),
        color = Theme.inkSoft,
        textAlign = TextAlign.Center,
    )
}

/** A sentence's words, each with the address of its Markdown link ("[Terms](https://…)") or none. */
fun linkedWords(sentence: String): List<Pair<String, String?>> {
    val found = mutableListOf<Pair<String, String?>>()
    var at = 0
    for (match in Regex("""\[([^\]]+)]\(([^)]+)\)""").findAll(sentence)) {
        if (match.range.first > at) found += sentence.substring(at, match.range.first) to null
        found += match.groupValues[1] to match.groupValues[2]
        at = match.range.last + 1
    }
    if (at < sentence.length) found += sentence.substring(at) to null
    return found
}
