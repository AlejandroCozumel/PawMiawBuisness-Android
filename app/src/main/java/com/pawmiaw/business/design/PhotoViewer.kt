package com.pawmiaw.business

import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.launch
import kotlin.math.min

//
//  Photos whole, on black (iOS PhotoViewer.swift): swipe from one to the next, pinch or double-tap
//  to see closer, the row of small ones under it, and swipe down (or Close, or back) to leave. In a
//  form it can also take one out or put it first. `PhotoThumb` is any photo of a page that opens it.
//

/** One of the viewer's photos. `load` reads it where an address alone is not enough (a record's file). */
data class ViewedPhoto(
    val id: String,
    val image: ImageBitmap? = null,
    val url: String? = null,
    val load: (suspend () -> ImageBitmap?)? = null,
    val caption: String? = null,
    val removable: Boolean = false,
    val movable: Boolean = false,
)

/** `onFirst` puts a photo in the first place. */
@Composable
fun PhotoViewer(photos: List<ViewedPhoto>, start: String, onRemove: ((String) -> Unit)? = null, onFirst: ((String) -> Unit)? = null, onDismiss: () -> Unit) {
    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        // The black is the window's own, so it reaches every edge of the screen.
        val ground = remember { ColorDrawable(android.graphics.Color.BLACK) }
        LaunchedEffect(view) { (view.parent as? DialogWindowProvider)?.window?.setBackgroundDrawable(ground) }
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            window.coverScreen()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        val scope = rememberCoroutineScope()
        val pager = rememberPagerState(initialPage = photos.indexOfFirst { it.id == start }.coerceAtLeast(0)) { photos.size }
        val index = pager.currentPage.coerceIn(0, photos.lastIndex)
        val photo = photos[index]
        var closer by remember { mutableStateOf(false) }
        LaunchedEffect(index) { closer = false }
        // "Put first" keeps the same photo on screen, in its new place.
        var following by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(following, photos.map { it.id }) {
            val place = photos.indexOfFirst { it.id == following }
            if (following != null && place == 0) {
                pager.scrollToPage(place)
                following = null
            }
        }
        val down = remember { Animatable(0f) }
        val far = with(LocalDensity.current) { 110.dp.toPx() }
        LaunchedEffect(far) { snapshotFlow { down.value }.collect { ground.alpha = ((1f - it / (far * 6)).coerceIn(0.4f, 1f) * 255).toInt() } }

        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 20.dp)) {
                if (photos.size > 1) {
                    Text(LF("%d of %d", index + 1, photos.size), style = Theme.text(15, FontWeight.Bold).monospacedDigit(), color = Color.White, modifier = Modifier.align(Alignment.Center))
                }
                Box(Modifier.align(Alignment.CenterEnd).heightIn(min = 44.dp).plainButton(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Text(L("Close"), style = Theme.text(15, FontWeight.Bold), color = Color.White)
                }
            }
            HorizontalPager(
                state = pager,
                key = { photos.getOrNull(it)?.id ?: it },
                userScrollEnabled = !closer,
                pageSpacing = 12.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .graphicsLayer { translationY = down.value }
                    .draggable(
                        rememberDraggableState { by -> scope.launch { down.snapTo((down.value + by).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        enabled = !closer,
                        onDragStopped = { if (down.value > far) onDismiss() else down.animateTo(0f) },
                    ),
            ) { page -> photos.getOrNull(page)?.let { PhotoZoom(it, active = page == index) { closer = it } } }

            Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                photo.caption.nonEmpty?.let {
                    Text(it, style = Theme.text(14, FontWeight.SemiBold), color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 20.dp))
                }
                if (photos.size > 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        photos.forEachIndexed { place, each ->
                            val on = place == index
                            val shape = RoundedCornerShape(10.dp)
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .graphicsLayer { alpha = if (on) 1f else 0.55f }
                                    .clip(shape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .plainButton(label = LF("Photo %d", place + 1)) { scope.launch { pager.animateScrollToPage(place) } },
                            ) { PhotoPicture(image = each.image, url = each.url, load = each.load, fills = true, modifier = Modifier.fillMaxSize().then(if (on) Modifier.border(3.dp, Color.White, shape) else Modifier)) }
                        }
                    }
                }
                val first = onFirst != null && photo.movable && index > 0
                val gone = onRemove != null && photo.removable
                if (first || gone) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (first) ViewerAction(L("Put first"), "arrow-left", Color.White, Modifier.weight(1f)) {
                            onFirst?.invoke(photo.id)
                            following = photo.id
                        }
                        if (gone) ViewerAction(L("Delete"), "trash-2", Color(0xFFFF9A8B), Modifier.weight(1f)) {
                            val last = photos.size == 1
                            onRemove?.invoke(photo.id)
                            if (last) onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerAction(title: String, icon: String, tint: Color, modifier: Modifier, action: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(CapsuleShape).background(Color.White.copy(alpha = 0.14f)).plainButton(onClick = action).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, 18.dp, tint = tint)
        Text(title, style = Theme.text(15, FontWeight.Bold), color = tint)
    }
}

/** A photo from memory, from its address, or read by `load`. */
@Composable
fun PhotoPicture(image: ImageBitmap? = null, url: String? = null, load: (suspend () -> ImageBitmap?)? = null, fills: Boolean = false, modifier: Modifier = Modifier) {
    val scale = if (fills) ContentScale.Crop else ContentScale.Fit
    var read by remember(url, load == null) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(url, load == null) { mutableStateOf(false) }
    if (image == null && load != null) LaunchedEffect(url) { read = load(); failed = read == null }
    val shown = image ?: read
    val asset = APIConfig.assetURL(url)
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            shown != null -> Image(shown, contentDescription = null, contentScale = scale, modifier = Modifier.matchParentSize())
            failed -> Glyph("image-off", 22.dp, tint = Theme.inkSoft)
            load != null -> CircularProgressIndicator(Modifier.size(20.dp), color = Theme.inkSoft, strokeWidth = 2.dp)
            asset != null -> SubcomposeAsyncImage(
                model = asset,
                contentDescription = null,
                contentScale = scale,
                modifier = Modifier.matchParentSize(),
                loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = Theme.inkSoft, strokeWidth = 2.dp) } },
                error = { Box(contentAlignment = Alignment.Center) { Glyph("image-off", 22.dp, tint = Theme.inkSoft) } },
            )
        }
    }
}

/** One photo of the viewer: whole, and closer with two fingers or a double tap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoZoom(photo: ViewedPhoto, active: Boolean, onCloser: (Boolean) -> Unit) {
    var read by remember(photo.id) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(photo.id) { mutableStateOf(false) }
    if (photo.image == null && photo.load != null) LaunchedEffect(photo.id) { read = photo.load.invoke(); failed = read == null }
    val memory = photo.image ?: read
    val painter: Painter? = when {
        memory != null -> remember(memory) { BitmapPainter(memory) }
        photo.load != null -> null
        else -> rememberAsyncImagePainter(APIConfig.assetURL(photo.url), contentScale = ContentScale.Fit).also { if (it.state is AsyncImagePainter.State.Error) failed = true }
    }
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var moved by remember(photo.id) { mutableStateOf(Offset.Zero) }
    val tell by rememberUpdatedState(onCloser)
    LaunchedEffect(active) { if (!active) { scale = 1f; moved = Offset.Zero } }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(photo.id) {
                fun put(next: Float, at: Offset, pan: Offset) {
                    val to = next.coerceIn(1f, 5f)
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    val point = at - centre
                    val limit = Offset(size.width * (to - 1) / 2, size.height * (to - 1) / 2)
                    val raw = point - (point - moved) * (to / scale) + pan
                    moved = Offset(raw.x.coerceIn(-limit.x, limit.x), raw.y.coerceIn(-limit.y, limit.y))
                    scale = to
                    tell(to > 1.01f)
                }
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || (fingers == 1 && scale > 1.01f)) {
                            put(scale * event.calculateZoom(), event.calculateCentroid(useCurrent = false).takeIf { it.isSpecified } ?: Offset.Zero, event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(photo.id) {
                detectTapGestures(onDoubleTap = { at ->
                    if (scale > 1.01f) {
                        scale = 1f
                        moved = Offset.Zero
                    } else {
                        val point = at - Offset(size.width / 2f, size.height / 2f)
                        scale = 2.5f
                        moved = point - point * 2.5f
                    }
                    tell(scale > 1.01f)
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        if (painter != null) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = moved.x; translationY = moved.y }) {
                val whole = painter.intrinsicSize
                if (!whole.isSpecified || whole.width <= 0f || whole.height <= 0f) {
                    with(painter) { draw(size) }
                    return@Canvas
                }
                val fit = min(size.width / whole.width, size.height / whole.height)
                val out = Size(whole.width * fit, whole.height * fit)
                translate((size.width - out.width) / 2, (size.height - out.height) / 2) {
                    // A logo with a clear background would be lost on the black.
                    if (out.width > 2 && out.height > 2) drawRect(Color.White, Offset(1f, 1f), Size(out.width - 2, out.height - 2))
                    with(painter) { draw(out) }
                }
            }
        }
        if (failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph("image-off", 28.dp, tint = Color.White.copy(alpha = 0.8f))
                Text(L("The photo could not be opened."), style = Theme.text(14, FontWeight.SemiBold), color = Color.White.copy(alpha = 0.8f))
            }
        } else if (painter == null || (painter is AsyncImagePainter && painter.state is AsyncImagePainter.State.Loading)) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
        }
    }
}

/** A photo of a page: a tap opens it whole, with the others shown beside it (`among`) one swipe away. */
@Composable
fun PhotoThumb(url: String, among: List<String> = emptyList(), name: String = L("The photo"), modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.plainButton(label = name) { open = true }) { content() }
    if (open) PhotoViewer(photos = among.ifEmpty { listOf(url) }.distinct().map { ViewedPhoto(id = it, url = it) }, start = url) { open = false }
}

/**
 * A dialog's window over the whole screen, the status bar and the home line included: without it
 * Android keeps the window under the status bar and its foot falls off the screen. What is inside
 * keeps clear of both with `safeDrawing`.
 */
internal fun Window.coverScreen() {
    setDimAmount(0f)
    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    attributes = attributes.apply {
        fitInsetsTypes = 0
        fitInsetsSides = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
}
