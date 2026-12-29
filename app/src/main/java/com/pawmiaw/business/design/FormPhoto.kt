package com.pawmiaw.business

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max

//
//  Photos in a form (iOS FormPhoto.swift; web form-photo.tsx, form-kit.css "Photos").
//
//  - `FormPhoto`: one photo (a client's, a pet's) as their avatar — 72, round, the camera badge
//    on its edge, initials or a paw until there is one. A tap opens the photo's drawer
//    (PhotoDrawer.kt): take or choose one, place it, turn it, delete it. × takes it off at once; a
//    SAVED one says "Removed when you save. Undo". Put it in its block's title (`FormBlock(action = …)`).
//  - `FormPhotos`: several (references, an incident's, a record's files): big squares across the
//    whole width. A tap opens them whole (PhotoViewer.kt); hold one and drag it to change the
//    order; × takes one out; the last square adds more ("2 of 6"), several at once up to the limit.
//  - `Initials(name)`: a form photo's placeholder.
//
//  Android: the system photo picker (`PickVisualMedia`) and the camera app (`TakePicture`, into
//  the app's FileProvider cache `photos/`, asking for the camera first since the app declares it).
//

/** iOS `Initials.letters(_:)`. */
object Initials {
    fun letters(name: String): String =
        name.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).map { it.first().toString() }.joinToString("").uppercase(appLocale)
}

/** A form's photo placeholder: the person's first two initials (web `Initials`). */
@Composable
fun Initials(name: String, modifier: Modifier = Modifier) {
    Text(Initials.letters(name), style = Theme.heading(20), modifier = modifier)
}

/** The camera, where the device has one (iOS `CameraPicker`). */
object CameraPicker {
    fun available(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}

/**
 * Opens the camera app (asking for the camera first when it isn't allowed yet); `onImage` gets the
 * photo's address once it is taken. iOS `CameraPicker` in a full-screen cover.
 */
@Composable
fun rememberCameraPicker(onImage: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val latest by rememberUpdatedState(onImage)
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pending
        pending = null
        if (ok && uri != null) latest(uri)
    }
    fun launchCamera() {
        val folder = File(context.cacheDir, "photos").apply { mkdirs() }
        val uri = fileUri(context, File(folder, "camera-${System.currentTimeMillis()}.jpg"))
        pending = uri
        runCatching { take.launch(uri) }.onFailure {
            pending = null
            Toast.error(L("That photo could not be read. Try another one."))
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) launchCamera() }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

/** `FormPhoto.Placeholder`, `FormPhoto.Shape`. */
object FormPhoto {
    sealed class Placeholder {
        /** The person's initials. */
        data class initials(val name: String) : Placeholder()
        /** A pet's species face (a paw when unknown). */
        data class species(val species: String?) : Placeholder()
        /** The add-a-photo picture. */
        data object image : Placeholder()
    }

    enum class Shape { circle, rounded }
}

/**
 * One photo as an avatar (web `FormPhoto`). `draft` is the new photo (or the saved one removed);
 * the form uploads it when it saves. `label`: what the photo is, for TalkBack ("Client photo").
 * `currentURL`: the photo already saved, shown until another is chosen or it is removed.
 * `removeSavedTitle`: the words that remove the SAVED photo ("Use the business’s logo").
 * `cut`: how much of the photo is kept; a circle for a round one, all of it otherwise.
 * `openRequest`: counts taps on something beside the photo that opens the same choice ("Change photo").
 */
@Composable
fun FormPhoto(
    label: String,
    currentURL: String? = null,
    draft: MutableState<PhotoDraft>,
    placeholder: FormPhoto.Placeholder = FormPhoto.Placeholder.image,
    shape: FormPhoto.Shape = FormPhoto.Shape.circle,
    size: Dp = 72.dp,
    hue: Hue? = null,
    allowsRemove: Boolean = true,
    removeSavedTitle: String? = null,
    removedNote: String = L("Removed when you save."),
    disabled: Boolean = false,
    key: String? = null,
    form: FormState? = null,
    openRequest: Int = 0,
    cut: PhotoCut? = null,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val saved = if (draft.value.removed) null else APIConfig.assetURL(currentURL)
    val hasImage = draft.value.preview != null || saved != null
    // The saved photo is on and may go.
    val savedRemovable = allowsRemove && draft.value.preview == null && saved != null
    val outline: Shape = if (shape == FormPhoto.Shape.circle) CircleShape else RoundedCornerShape(Theme.boxRadius)
    val error = key?.let { form?.error(it) }

    fun removeShown() {
        draft.value = PhotoDraft(removed = draft.value.preview == null)
    }
    LaunchedEffect(draft.value.data) { if (draft.value.data != null && key != null) form?.clear(key) }

    val seen = remember { intArrayOf(openRequest) }
    LaunchedEffect(openRequest) {
        if (openRequest != seen[0]) {
            seen[0] = openRequest
            if (!disabled) open = true
        }
    }

    Column(modifier.formScrollTarget(key ?: label, form), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            val isEnabled = !disabled && LocalIsEnabled.current
            val words = "$label: ${if (hasImage) L("see or change the photo") else L("add a photo")}"
            Box(
                Modifier
                    .size(size)
                    .then(
                        if (hasImage) Modifier.border(Theme.borderWidth * 2, Theme.mix(shownHue.color, 55.0, Theme.borderSoft), outline).padding(Theme.borderWidth)
                        else Modifier
                    )
                    .clip(outline)
                    .background(Theme.wash(shownHue.color, 24.0))
                    .then(
                        if (hasImage) Modifier.border(Theme.borderWidth, Theme.surface, outline)
                        else if (shape == FormPhoto.Shape.circle) Modifier.dashedBorder(Theme.borderWidth, Theme.mix(shownHue.color, 70.0, Theme.borderSoft), null, 5.dp, 4.dp)
                        else Modifier.dashedBorder(Theme.borderWidth, Theme.mix(shownHue.color, 70.0, Theme.borderSoft), Theme.boxRadius, 5.dp, 4.dp)
                    )
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = isEnabled) { open = true }
                    .semantics { contentDescription = words },
                contentAlignment = Alignment.Center,
            ) {
                val preview = draft.value.preview
                when {
                    preview != null -> Image(preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    saved != null -> SubcomposeAsyncImage(
                        model = saved,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                        loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = Theme.inkSoft, strokeWidth = 2.dp) } },
                    )
                    else -> {
                        val ink = shownHue.ink
                        when (placeholder) {
                            is FormPhoto.Placeholder.initials -> if (Initials.letters(placeholder.name).isNotEmpty()) {
                                Text(Initials.letters(placeholder.name), style = Theme.heading(20), color = ink)
                            } else {
                                Glyph("image-plus", 24.dp, tint = ink)
                            }
                            is FormPhoto.Placeholder.species -> Glyph(PetAvatar.glyph(placeholder.species), 26.dp, tint = ink)
                            FormPhoto.Placeholder.image -> Glyph("image-plus", 24.dp, tint = ink)
                        }
                    }
                }
            }
            if (!disabled) {
                // The camera badge on its edge.
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 2.dp, y = 2.dp)
                        .size(28.dp)
                        .background(Theme.blue, CircleShape)
                        .border(Theme.borderWidth, Theme.surface, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Glyph("camera", 14.dp, tint = Theme.onBlue) }
            }
            if (!disabled && (draft.value.preview != null || savedRemovable)) {
                CornerButton(
                    icon = "x",
                    label = if (draft.value.preview != null) L("Remove the new photo") else (removeSavedTitle ?: L("Remove photo")),
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp),
                ) { removeShown() }
            }
        }
        if (draft.value.removed) {
            FlowLayout(spacing = 4.dp, centered = true, modifier = Modifier) {
                Text(removedNote, style = Theme.text(12), color = Theme.inkSoft, textAlign = TextAlign.Center)
                Text(
                    L("Undo"),
                    style = Theme.text(12, FontWeight.Bold),
                    color = Theme.blueText,
                    modifier = Modifier.plainButton { draft.value = draft.value.copy(removed = false) },
                )
            }
        }
        if (error != null) {
            FieldError(error)
        }
    }
    if (open) {
        PhotoDrawer(
            title = label, currentURL = currentURL, draft = draft,
            cut = cut ?: if (shape == FormPhoto.Shape.circle) PhotoCut.circle else PhotoCut.whole,
            allowsRemove = allowsRemove, removeSavedTitle = removeSavedTitle,
        ) { open = false }
    }
}

/** The × (or ↶) on a photo's corner: a 24 navy circle with a white edge, in a 40 touch area. */
@Composable
private fun CornerButton(icon: String, label: String, modifier: Modifier = Modifier, action: () -> Unit) {
    Box(modifier.size(40.dp).plainButton(label = label, onClick = action), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(24.dp).background(Theme.inkStrong, CircleShape).border(Theme.borderWidth, Theme.surface, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Glyph(icon, 12.dp, tint = Theme.surface) }
    }
}

/**
 * One of `FormPhotos`' photos. `busy`: still uploading (shown, not yet removable); `dimmed`:
 * faded (a saved one to be removed on save); `caption`: over its foot (a file's name, "Removed on
 * save"); `movable`: it can change places with the others; `load`: reads the picture where an
 * address alone is not enough (a record's file); `removeIcon`: the corner control (× unless told:
 * ↶ to keep a removed one).
 */
data class FormPhotoItem(
    val id: String,
    val image: ImageBitmap? = null,
    val url: String? = null,
    val busy: Boolean = false,
    val dimmed: Boolean = false,
    val caption: String? = null,
    val movable: Boolean = true,
    val load: (suspend () -> ImageBitmap?)? = null,
    val removeIcon: String = "x",
    val removeLabel: String? = null,
) {
    val isPicture: Boolean get() = image != null || url != null || load != null
}

/** Where each of `FormPhotos`' squares goes: three across a phone, more where there is room (pixels). */
class PhotoGrid(val width: Int, private val gap: Int, least: Int) {
    val columns: Int = max(3, (width + gap) / (least + gap))
    val side: Int = ((width - gap * (columns - 1)) / columns).coerceAtLeast(0)

    fun origin(index: Int) = IntOffset((index % columns) * (side + gap), (index / columns) * (side + gap))

    fun height(count: Int): Int {
        val rows = (count + columns - 1) / columns
        return if (rows == 0) 0 else rows * side + (rows - 1) * gap
    }

    /** The place whose square is under a point, among [count]. */
    fun place(at: Offset, count: Int): Int {
        val column = (at.x / (side + gap)).toInt().coerceIn(0, columns - 1)
        val row = (at.y / (side + gap)).toInt().coerceAtLeast(0)
        return (row * columns + column).coerceIn(0, max(0, count - 1))
    }
}

/** Moves one entry to the place of another. */
fun <T> List<T>.moved(from: T, to: T): List<T> {
    val source = indexOf(from)
    val target = indexOf(to)
    if (source < 0 || target < 0 || source == target) return this
    return toMutableList().also { it.add(target, it.removeAt(source)) }
}

/** Several at once, in the order they are tapped (Android 13 on). */
private class PickPhotosInOrder(most: Int) : ActivityResultContracts.PickMultipleVisualMedia(most) {
    override fun createIntent(context: Context, input: PickVisualMediaRequest) =
        super.createIntent(context, input).putExtra("android.provider.extra.PICK_IMAGES_IN_ORDER", true)
}

/**
 * Several photos (web `FormPhotos`): squares across the whole width, then the one that adds more
 * ("Add a photo", "2 of 6"). A tap opens them whole; `onMove` lets one be held and dragged to
 * another place, with its number on its corner (and TalkBack's Move before / Move after); × takes
 * one out (a spinner instead while it uploads). Photos come shrunk and as JPEG (`onAdd`), or as the
 * picker's addresses (`onPick`) where the form reads them itself (a camera photo too). `face` draws
 * one that isn't a picture (a PDF); `extra`: more ways to add, under the photos ("Choose files").
 */
@Composable
fun FormPhotos(
    label: String,
    items: List<FormPhotoItem>,
    max: Int,
    adding: Boolean = false,
    disabled: Boolean = false,
    hue: Hue? = null,
    onAdd: ((List<ByteArray>) -> Unit)? = null,
    onPick: ((List<Uri>) -> Unit)? = null,
    onRemove: (String) -> Unit,
    onMove: ((String, String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    face: @Composable (FormPhotoItem) -> Unit = { FormPhotoFace(it) },
    extra: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var loading by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<String?>(null) }
    var width by remember { mutableIntStateOf(0) }
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val left = max(0, max - items.size)
    val camera = CameraPicker.available(context)
    val leftNow by rememberUpdatedState(left)
    val reorders = onMove != null && !disabled && items.count { it.movable } > 1

    fun take(uris: List<Uri>) {
        val usable = uris.take(leftNow)
        if (usable.isEmpty()) return
        choosing = false
        if (onPick != null) {
            onPick(usable)
            return
        }
        loading = true
        scope.launch {
            try {
                val datas = usable.mapNotNull { ImageUpload.load(it) }
                if (datas.size < usable.size) Toast.error(L("That photo could not be read. Try another one."))
                if (datas.isNotEmpty()) onAdd?.invoke(datas)
            } finally {
                loading = false
            }
        }
    }

    // Several at a time while two or more fit, one when one does.
    val pickMany = rememberLauncherForActivityResult(remember(left) { PickPhotosInOrder(max(2, left)) }) { take(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) take(listOf(uri)) }
    val openCamera = rememberCameraPicker { take(listOf(it)) }
    fun openLibrary() {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (left >= 2) pickMany.launch(request) else pickOne.launch(request)
    }

    val density = LocalDensity.current
    val grid = remember(width, density) { with(density) { PhotoGrid(width, 12.dp.roundToPx(), 116.dp.roundToPx()) } }
    val side = with(density) { grid.side.toDp() }
    val count = items.size + if (!disabled && left > 0) 1 else 0

    // The one held, where the finger is and where it took it; the order while it is held: two quick
    // moves can come before the form's own order is drawn again.
    var held by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var order by remember { mutableStateOf(emptyList<String>()) }
    val itemsNow by rememberUpdatedState(items)
    val moveNow by rememberUpdatedState(onMove)

    Column(modifier.fillMaxWidth().semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { width = it.width }
                .height(with(density) { grid.height(count).toDp() })
                .then(
                    if (!reorders) Modifier else Modifier.pointerInput(grid) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { at ->
                                val index = grid.place(at, itemsNow.size)
                                val origin = grid.origin(index).toOffset()
                                val item = itemsNow.getOrNull(index)
                                val inside = at.x - origin.x in 0f..grid.side.toFloat() && at.y - origin.y in 0f..grid.side.toFloat()
                                if (item != null && inside && item.movable && !item.busy) {
                                    grab = at - origin
                                    finger = at
                                    order = itemsNow.map { it.id }
                                    held = item.id
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDrag = { change, _ ->
                                val id = held ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                finger = change.position
                                val target = grid.place(finger - grab + Offset(grid.side / 2f, grid.side / 2f), order.size)
                                val taken = order.getOrNull(target)
                                if (taken != null && taken != id && itemsNow.firstOrNull { it.id == taken }?.movable == true) {
                                    order = order.moved(id, taken)
                                    moveNow?.invoke(id, taken)
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDragEnd = { held = null },
                            onDragCancel = { held = null },
                        )
                    }
                ),
        ) {
            if (width > 0) {
                items.forEachIndexed { index, item ->
                    key(item.id) {
                        val moving = held == item.id
                        PhotoPlaceSlot(target = grid.origin(index), held = if (moving) (finger - grab).round() else null) {
                            PhotoSquare(
                                item, side, moving = moving,
                                words = item.caption ?: "$label ${index + 1}",
                                number = if (reorders && item.movable) items.take(index + 1).count { it.movable } else null,
                                removeLabel = item.removeLabel ?: LF("Remove photo %d", index + 1),
                                before = items.getOrNull(index - 1)?.takeIf { reorders && item.movable && it.movable }?.let { other -> { onMove?.invoke(item.id, other.id); Unit } },
                                after = items.getOrNull(index + 1)?.takeIf { reorders && item.movable && it.movable }?.let { other -> { onMove?.invoke(item.id, other.id); Unit } },
                                onOpen = if (item.isPicture) ({ if (held == null) opened = item.id }) else null,
                                onRemove = if (item.busy || disabled) null else ({ onRemove(item.id) }),
                                face = face,
                            )
                        }
                    }
                }
                if (!disabled && left > 0) {
                    PhotoPlaceSlot(target = grid.origin(items.size), held = null) {
                        AddPhotoSquare(side, shownHue, busy = adding || loading, taken = items.size, max = max) { if (camera) choosing = true else openLibrary() }
                    }
                }
            }
        }
        if (reorders) Text(L("Hold a photo and drag it to change the order."), style = Theme.text(13), color = Theme.inkSoft)
        extra?.invoke()
    }

    if (choosing) {
        AppSheet(onDismissRequest = { choosing = false }) {
            ProviderModal(title = L("Add photos"), subtitle = if (left == 1) L("One more fits.") else LF("You can add up to %d.", left), hugsBody = true) {
                PhotoSources(busy = loading, onCamera = openCamera, onLibrary = { openLibrary() })
            }
        }
    }
    opened?.let { start ->
        PhotoViewer(
            photos = items.filter { it.isPicture }.map {
                ViewedPhoto(it.id, it.image, it.url, it.load, it.caption, removable = !it.busy && !it.dimmed, movable = it.movable)
            },
            start = start,
            onRemove = if (disabled) null else onRemove,
            onFirst = if (!reorders) null else ({ id -> items.firstOrNull { it.movable }?.let { first -> if (first.id != id) onMove?.invoke(id, first.id) } }),
        ) { opened = null }
    }
}

/** One square of the grid: it glides to its place, follows the finger while held, and drops from there. */
@Composable
private fun PhotoPlaceSlot(target: IntOffset, held: IntOffset?, content: @Composable () -> Unit) {
    val at = remember { Animatable(target, IntOffset.VectorConverter) }
    // While held, the glide's own place follows the finger: let go, it sets off from there.
    LaunchedEffect(target, held) {
        if (held != null) at.snapTo(held) else at.animateTo(target, spring(dampingRatio = 0.82f, stiffness = 380f))
    }
    Box(Modifier.zIndex(if (held != null) 1f else 0f).offset { held ?: at.value }) { content() }
}

@Composable
private fun PhotoSquare(
    item: FormPhotoItem,
    side: Dp,
    moving: Boolean,
    words: String,
    number: Int?,
    removeLabel: String,
    before: (() -> Unit)?,
    after: (() -> Unit)?,
    onOpen: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    face: @Composable (FormPhotoItem) -> Unit,
) {
    val tile = RoundedCornerShape(Theme.boxRadius)
    val lift by animateFloatAsState(if (moving) 1f else 0f, label = "lift")
    val beforeWords = L("Move before")
    val afterWords = L("Move after")
    Box(
        Modifier
            .size(side)
            .graphicsLayer {
                scaleX = 1f + 0.08f * lift
                scaleY = 1f + 0.08f * lift
                shadowElevation = 14.dp.toPx() * lift
                shape = tile
                clip = false
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (item.dimmed) 0.45f else 1f }
                .clip(tile)
                .background(Theme.surfaceMuted)
                .border(Theme.borderWidth, if (moving) Theme.blue else Theme.borderSoft, tile)
                .semantics {
                    contentDescription = words
                    customActions = listOfNotNull(
                        before?.let { CustomAccessibilityAction(beforeWords) { it(); true } },
                        after?.let { CustomAccessibilityAction(afterWords) { it(); true } },
                    )
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = onOpen != null && LocalIsEnabled.current) { onOpen?.invoke() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxSize().padding(Theme.borderWidth), contentAlignment = Alignment.Center) { face(item) }
            item.caption?.let {
                Text(
                    it, style = Theme.text(11, FontWeight.Bold), color = Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Theme.surface.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (item.busy) {
            Box(Modifier.fillMaxSize().background(Theme.surface.copy(alpha = 0.55f), tile), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Theme.blue, strokeWidth = 2.dp)
            }
        }
        if (number != null && !moving) {
            Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).background(Theme.inkStrong, CircleShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                Text("$number", style = brandText(12, FontWeight.ExtraBold), color = Theme.surface)
            }
        }
        if (onRemove != null && !moving) {
            CornerButton(icon = item.removeIcon, label = removeLabel, modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp), action = onRemove)
        }
    }
}

@Composable
private fun AddPhotoSquare(side: Dp, hue: Hue, busy: Boolean, taken: Int, max: Int, action: () -> Unit) {
    val tile = RoundedCornerShape(Theme.boxRadius)
    Column(
        Modifier
            .size(side)
            .background(Theme.wash(hue.color, 10.0), tile)
            .dashedBorder(Theme.borderWidth, Theme.mix(hue.color, 70.0, Theme.borderSoft), Theme.boxRadius, 5.dp, 4.dp)
            .plainButton(enabled = !busy, onClick = action)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = hue.ink, strokeWidth = 2.dp) else Glyph("image-plus", 24.dp, tint = hue.ink)
        Text(L("Add a photo"), style = Theme.text(13, FontWeight.Bold), color = Theme.inkStrong, textAlign = TextAlign.Center)
        Text(LF("%d of %d", taken, max), style = Theme.text(12, FontWeight.SemiBold).monospacedDigit(), color = Theme.inkSoft)
    }
}

/** A square's picture: its image, else its address. */
@Composable
fun FormPhotoFace(item: FormPhotoItem) {
    PhotoPicture(image = item.image, url = item.url, load = item.load, fills = true, modifier = Modifier.fillMaxSize())
}
