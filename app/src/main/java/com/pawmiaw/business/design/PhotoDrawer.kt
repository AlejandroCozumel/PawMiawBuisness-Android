package com.pawmiaw.business

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

//
//  Choosing one photo (the owner, 29 Dec 2026; the same on iOS and the web).
//
//  - Nothing yet: two big buttons, the camera and your photos.
//  - A new one: large, as it will be seen. Drag and pinch place it inside the circle or the square
//    (a report's photo is never cut); Turn, Change and Delete with it, and "Use this photo".
//  - The saved one: large, with Change and Delete.
//
//  `PhotoSources` is the first step alone, for the places that take several.
//

/** How much of a photo a field keeps. */
enum class PhotoCut {
    /** A face: placed in a circle. */
    circle,
    /** A product: placed in a square. */
    square,
    /** A logo: placed in a square, and it may be smaller than it (white around it). */
    logo,
    /** All of it (a report's photo, a room, a place). */
    whole;

    val places: Boolean get() = this != whole
}

/** The arithmetic of placing a photo, and what is kept of it: parts of the photo in fractions of its size. */
object PhotoCrop {
    /** The largest square in its middle. */
    fun centred(width: Int, height: Int): Rect = square(width, height, min(width, height).toFloat())

    /** The square that holds all of it (white where there is no photo). */
    fun whole(width: Int, height: Int): Rect = square(width, height, max(width, height).toFloat())

    private fun square(width: Int, height: Int, side: Float): Rect {
        val left = (width - side) / 2 / width
        val top = (height - side) / 2 / height
        return Rect(left, top, left + side / width, top + side / height)
    }

    /** Where the photo's edge may be on one axis: over the whole frame, or in its middle when it is smaller. */
    fun held(at: Float, length: Float, start: Float, side: Float): Float =
        if (length <= side) start + (side - length) / 2 else at.coerceIn(start + side - length, start)

    /** Only the part inside [part], at most 1600 px; white where there is no photo. */
    fun cut(image: Bitmap, part: Rect): Bitmap {
        val width = part.width * image.width
        val height = part.height * image.height
        if (width <= 0 || height <= 0) return image
        val scale = min(1f, 1600 / max(width, height))
        val out = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val left = -part.left * image.width * scale
        val top = -part.top * image.height * scale
        canvas.drawBitmap(image, null, RectF(left, top, left + image.width * scale, top + image.height * scale), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** A quarter turn to the right. */
    fun turned(image: Bitmap): Bitmap =
        Bitmap.createBitmap(image, 0, 0, image.width, image.height, Matrix().apply { postRotate(90f) }, true)
}

@Composable
fun PhotoDrawer(
    title: String,
    currentURL: String? = null,
    draft: MutableState<PhotoDraft>,
    cut: PhotoCut = PhotoCut.whole,
    allowsRemove: Boolean = true,
    removeSavedTitle: String? = null,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismissRequest = onDismiss) { PhotoDrawerBody(title, currentURL, draft, cut, allowsRemove, removeSavedTitle) }
}

@Composable
private fun PhotoDrawerBody(title: String, currentURL: String?, draft: MutableState<PhotoDraft>, cut: PhotoCut, allowsRemove: Boolean, removeSavedTitle: String?) {
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf(draft.value.original) }
    // Where it was placed: read when the photo is used, never drawn from here.
    val placement = remember { arrayOf(draft.value.placement) }
    // Something was chosen, turned or moved and not used yet.
    var changed by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }

    val saved = if (draft.value.removed) null else currentURL.nonEmpty
    val asksWhere = choosing || (image == null && saved == null)
    val placing = image != null && !asksWhere

    fun take(uri: Uri) {
        loading = true
        scope.launch {
            val picked = ImageUpload.image(uri)
            loading = false
            if (picked == null) {
                Toast.error(L("That photo could not be read. Try another one."))
            } else {
                image = picked
                placement[0] = null
                changed = true
                choosing = false
            }
        }
    }
    val library = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) take(uri) }
    val openCamera = rememberCameraPicker { take(it) }
    fun openLibrary() = library.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    fun use() {
        val whole = image ?: return
        loading = true
        scope.launch {
            val part = placement[0]
            val made = withContext(Dispatchers.Default) {
                val kept = if (cut.places) PhotoCrop.cut(whole, part ?: if (cut == PhotoCut.logo) PhotoCrop.whole(whole.width, whole.height) else PhotoCrop.centred(whole.width, whole.height)) else whole
                ImageUpload.jpeg(kept)?.let { data -> data to ImageUpload.decoded(data) }
            }
            loading = false
            if (made == null) {
                Toast.error(L("That photo could not be read. Try another one."))
            } else {
                draft.value = PhotoDraft(data = made.first, preview = made.second?.asImageBitmap(), original = whole, placement = part)
                dismiss()
            }
        }
    }

    ProviderModal(
        title = title,
        isDirty = changed,
        primaryTitle = if (placing) L("Use this photo") else null,
        primaryIcon = "check",
        isWorking = placing && loading,
        cancelTitle = if (image == null && !asksWhere) L("Close") else L("Cancel"),
        onBack = if (choosing && (image != null || saved != null)) ({ choosing = false }) else null,
        hugsBody = true,
        onPrimary = if (placing) ({ use() }) else null,
    ) {
        if (asksWhere) {
            PhotoSources(busy = loading, onCamera = openCamera, onLibrary = { openLibrary() })
        } else {
            val shown = image
            val tools: @Composable (Modifier) -> Unit = { each ->
                if (shown != null) {
                    PhotoTool(L("Turn"), "rotate-cw", each) {
                        image = PhotoCrop.turned(shown)
                        placement[0] = null
                        changed = true
                    }
                }
                val camera = CameraPicker.available(LocalContext.current)
                PhotoTool(L("Change"), "images", each, busy = loading) { if (camera) choosing = true else openLibrary() }
                if (if (shown != null) draft.value.preview != null else allowsRemove) {
                    PhotoTool(if (shown == null) removeSavedTitle ?: L("Delete") else L("Delete"), "trash-2", each, tint = Theme.coralText) {
                        // The new one goes back out; the saved one goes when the form is saved.
                        draft.value = PhotoDraft(removed = shown == null)
                        dismiss()
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // On a wide drawer the tools go beside the photo, so all of it fits.
                val beside = maxWidth >= 460.dp
                val photo: @Composable (Modifier) -> Unit = { size ->
                    PhotoLarge(shown, saved, cut, placement, size) { changed = true }
                }
                if (beside) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        photo(Modifier.weight(1f))
                        Column(Modifier.width(124.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { tools(Modifier.fillMaxWidth()) }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        photo(Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { tools(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** The photo as large as the drawer lets it be: the new one to place, or the saved one. */
@Composable
private fun PhotoLarge(image: Bitmap?, saved: String?, cut: PhotoCut, placement: Array<Rect?>, modifier: Modifier, onMove: () -> Unit) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    val tallest = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    val description = L("The photo")
    if (image != null && !cut.places) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Image(image.asImageBitmap(), contentDescription = description, contentScale = ContentScale.Fit, modifier = Modifier.heightIn(max = tallest).clip(shape))
        }
        return
    }
    BoxWithConstraints(modifier) {
        val height = min(maxWidth, tallest)
        Box(Modifier.fillMaxWidth().height(height).clip(shape).background(if (cut == PhotoCut.logo && image != null) Color.White else Theme.surfaceMuted), contentAlignment = Alignment.Center) {
            if (image != null) {
                PhotoPlacer(image, cut, placement, onMove)
            } else if (saved != null) {
                // The saved one was already placed: its circle or square, on the whole width.
                PhotoPicture(url = saved, fills = cut == PhotoCut.circle || cut == PhotoCut.square, modifier = if (cut == PhotoCut.whole) Modifier.fillMaxSize() else Modifier.size(height).then(if (cut == PhotoCut.circle) Modifier.padding(6.dp).clip(CircleShape) else Modifier))
            }
        }
    }
}

/**
 * The photo under its frame, moved with a finger and made bigger with two (or a double tap): what
 * the circle or the square in the middle shows is what is kept; the rest of the photo is faded.
 */
@Composable
private fun PhotoPlacer(image: Bitmap, cut: PhotoCut, placement: Array<Rect?>, onMove: () -> Unit) {
    val picture = remember(image) { image.asImageBitmap() }
    var box by remember(image) { mutableStateOf(IntSize.Zero) }
    var scale by remember(image) { mutableStateOf(0f) }
    var corner by remember(image) { mutableStateOf(Offset.Zero) }
    var moved by remember(image) { mutableStateOf(false) }
    val latest by rememberUpdatedState(onMove)

    val side = min(box.width, box.height).toFloat()
    val start = Offset((box.width - side) / 2, (box.height - side) / 2)
    val fill = if (side > 0) max(side / image.width, side / image.height) else 1f
    val least = if (cut == PhotoCut.logo && side > 0) min(side / image.width, side / image.height) else fill

    fun put(newScale: Float, newCorner: Offset) {
        scale = newScale
        corner = Offset(
            PhotoCrop.held(newCorner.x, image.width * newScale, start.x, side),
            PhotoCrop.held(newCorner.y, image.height * newScale, start.y, side),
        )
        val w = image.width * scale
        val h = image.height * scale
        placement[0] = Rect((start.x - corner.x) / w, (start.y - corner.y) / h, (start.x - corner.x + side) / w, (start.y - corner.y + side) / h)
    }
    fun zoom(by: Float, around: Offset, pan: Offset) {
        val next = (scale * by).coerceIn(least, fill * 6)
        val ratio = next / scale
        put(next, around - (around - corner) * ratio + pan)
        moved = true
        latest()
    }

    val fade = Theme.surface.copy(alpha = 0.78f)
    val edge = Theme.borderSoft
    val description = L("The photo")
    val hint = L("Drag and pinch to place it")
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "$description. $hint" }
            .onSizeChanged { size ->
                if (size != box && size.width > 0 && size.height > 0) {
                    val before = placement[0]
                    box = size
                    val part = before ?: if (cut == PhotoCut.logo) PhotoCrop.whole(image.width, image.height) else PhotoCrop.centred(image.width, image.height)
                    val s = min(size.width, size.height).toFloat()
                    val from = Offset((size.width - s) / 2, (size.height - s) / 2)
                    scale = s / (part.width * image.width)
                    corner = Offset(from.x - part.left * image.width * scale, from.y - part.top * image.height * scale)
                }
            }
            .pointerInput(image, box) { detectTransformGestures { centroid, pan, by, _ -> zoom(by, centroid, pan) } }
            .pointerInput(image, box) {
                detectTapGestures(onDoubleTap = { at -> if (scale > fill * 1.05f) zoom(fill / scale, at, Offset.Zero) else zoom(2 * fill / scale, at, Offset.Zero) })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (scale <= 0f || side <= 0f) return@Canvas
            drawImage(
                picture,
                dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()),
                dstSize = IntSize((image.width * scale).roundToInt().coerceAtLeast(1), (image.height * scale).roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium,
            )
            val round = cut == PhotoCut.circle
            val inset = if (round) 6.dp.toPx() else 0f
            val frame = Rect(start, Size(side, side)).deflate(inset)
            val window = Path().apply { if (round) addOval(frame) else addRect(frame) }
            clipPath(window, ClipOp.Difference) { drawRect(fade) }
            if (round) drawCircle(Color.White, radius = frame.width / 2, center = frame.center, style = Stroke(3.dp.toPx()))
            else if (box.width != box.height) drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(3.dp.toPx()))
        }
        if (cut == PhotoCut.logo) Box(Modifier.fillMaxSize().border(Theme.borderWidth, edge, RoundedCornerShape(Theme.boxRadius)))
        if (!moved) {
            Text(
                hint,
                style = Theme.text(13, FontWeight.Bold),
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).background(Color.Black.copy(alpha = 0.55f), CapsuleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Where the photo comes from: the camera (where there is one) and your photos. */
@Composable
fun PhotoSources(busy: Boolean = false, onCamera: () -> Unit, onLibrary: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (CameraPicker.available(LocalContext.current)) PhotoSource(L("Take a photo"), "camera", Hue.sky, false, !busy, Modifier.weight(1f), onCamera)
        PhotoSource(L("Choose from your photos"), "images", Hue.lavender, busy, !busy, Modifier.weight(1f), onLibrary)
    }
}

@Composable
private fun PhotoSource(title: String, icon: String, hue: Hue, busy: Boolean, enabled: Boolean, modifier: Modifier, action: () -> Unit) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    Column(
        modifier
            .heightIn(min = 156.dp)
            .clip(shape)
            .background(Theme.surface)
            .border(Theme.borderWidth, Theme.borderSoft, shape)
            .plainButton(enabled = enabled, onClick = action)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(64.dp).background(Theme.wash(hue.color, 45.0), CircleShape), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = hue.ink, strokeWidth = 2.dp) else Glyph(icon, 28.dp, tint = hue.ink)
        }
        Text(title, style = Theme.text(15, FontWeight.Bold), color = Theme.inkStrong, textAlign = TextAlign.Center)
    }
}

/** One of the things to do with the photo. */
@Composable
private fun PhotoTool(title: String, icon: String, modifier: Modifier, tint: Color = Theme.inkStrong, busy: Boolean = false, action: () -> Unit) {
    Column(
        modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(Theme.boxRadius))
            .background(Theme.surfaceMuted)
            .plainButton(enabled = !busy, onClick = action)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = tint, strokeWidth = 2.dp) else Glyph(icon, 20.dp, tint = tint)
        Text(title, style = Theme.text(13, FontWeight.Bold), color = tint, textAlign = TextAlign.Center, maxLines = 2)
    }
}
