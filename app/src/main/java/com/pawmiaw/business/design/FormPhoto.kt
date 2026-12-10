package com.pawmiaw.business

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

//
//  Photos in a form (iOS FormPhoto.swift; web form-photo.tsx, form-kit.css "Photos").
//
//  - `FormPhoto`: one photo (a client's, a pet's) as their avatar — 72, round, the camera badge
//    on its edge, initials or a paw until there is one. A tap chooses one (the photo picker, or
//    the camera where there is one); it shows at once, and × takes a new one back out before
//    saving. Put it in its block's title (`FormBlock(action = …)`). A photo is shrunk to fit
//    (ImageUpload), never refused for its size; and the SAVED photo can be removed ("Removed
//    when you save. Undo") from the × on it, its long-press menu, or the menu a tap opens.
//  - `FormPhotos`: several (references, a report's, evidence): thumbnails that open full screen,
//    × on each, a spinner while one uploads, then the tile that adds more ("2 of 6"), several at
//    once up to the limit.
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

/** Upload-ready JPEG and its preview from a picked or taken photo; null when it can't be read. */
private suspend fun readPhoto(uri: Uri): Pair<ByteArray, ImageBitmap?>? {
    val data = ImageUpload.load(uri) ?: return null
    val preview = withContext(Dispatchers.Default) { runCatching { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }.getOrNull() }
    return data to preview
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
 * `openRequest`: counts taps on something beside the photo that opens the same choice ("Change photo").
 */
@OptIn(ExperimentalFoundationApi::class)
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
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val choosing = remember { mutableStateOf(false) }
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val saved = if (draft.value.removed) null else APIConfig.assetURL(currentURL)
    val hasImage = draft.value.preview != null || saved != null
    // The saved photo is on and may go.
    val savedRemovable = allowsRemove && draft.value.preview == null && saved != null
    val outline: Shape = if (shape == FormPhoto.Shape.circle) CircleShape else RoundedCornerShape(Theme.boxRadius)
    val error = key?.let { form?.error(it) }
    val camera = CameraPicker.available(context)

    fun take(uri: Uri) {
        loading = true
        scope.launch {
            try {
                val read = readPhoto(uri)
                if (read == null) {
                    Toast.error(L("That photo could not be read. Try another one."))
                } else {
                    draft.value = draft.value.copy(data = read.first, preview = read.second, removed = false)
                    if (key != null) form?.clear(key)
                }
            } finally {
                loading = false
            }
        }
    }

    val library = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) take(uri) }
    val openCamera = rememberCameraPicker { take(it) }
    fun openLibrary() = library.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun clearNew() {
        draft.value = draft.value.copy(data = null, preview = null)
    }
    fun removeShown() {
        if (draft.value.preview != null) clearNew() else draft.value = draft.value.copy(removed = true)
    }
    // The camera or anything to remove: ask; else straight to the library.
    fun tap() {
        if (camera || draft.value.preview != null || savedRemovable) choosing.value = true else openLibrary()
    }

    val seen = remember { intArrayOf(openRequest) }
    LaunchedEffect(openRequest) {
        if (openRequest != seen[0]) {
            seen[0] = openRequest
            if (!disabled) tap()
        }
    }

    Column(modifier.formScrollTarget(key ?: label, form), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            val isEnabled = !disabled && !loading && LocalIsEnabled.current
            val words = "$label: ${if (hasImage) L("change photo") else L("add a photo")}"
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
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = isEnabled,
                        onClickLabel = null,
                        onLongClick = { if (!disabled) choosing.value = true },
                        onClick = { tap() },
                    )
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
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Theme.blue, strokeWidth = 2.dp)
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
            // The choice a tap (or a long press) opens, under the photo (iOS's confirmation dialog / context menu).
            Box(Modifier.align(Alignment.BottomStart)) {
                AppMenu(label = { Box(Modifier.size(0.dp)) }, expanded = choosing) {
                    item(L("Choose from library"), icon = "images") { openLibrary() }
                    if (camera) item(L("Take a photo"), icon = "camera") { openCamera() }
                    if (draft.value.preview != null) {
                        item(L("Remove the new photo"), icon = "x", destructive = true) { clearNew() }
                    } else if (savedRemovable) {
                        item(removeSavedTitle ?: L("Remove photo"), icon = "trash-2", destructive = true) { draft.value = draft.value.copy(removed = true) }
                    }
                }
            }
        }
        if (draft.value.removed) {
            FlowLayout(spacing = 4.dp, centered = true, modifier = Modifier.widthIn(max = 160.dp)) {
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
            Text(error, style = Theme.text(12, FontWeight.Medium), color = Theme.coral, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 160.dp))
        }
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
 * faded (a saved one to be removed on save); `caption`: under the thumbnail (a file's name,
 * "Removed on save"); `place`: its place in the upload order, on its corner; `removeIcon`: the
 * corner control (× unless told: ↶ to keep a removed one).
 */
data class FormPhotoItem(
    val id: String,
    val image: ImageBitmap? = null,
    val url: String? = null,
    val busy: Boolean = false,
    val dimmed: Boolean = false,
    val caption: String? = null,
    val place: Int? = null,
    val removeIcon: String = "x",
    val removeLabel: String? = null,
)

/**
 * Several photos (web `FormPhotos`): 88 thumbnails that open full screen with a tap, × on each (a
 * spinner instead while one uploads), then the tile that adds more — "Add a photo", "2 of 6",
 * several at once up to `max`, the camera too. Photos come shrunk and as JPEG (`onAdd`), or as
 * the picker's addresses (`onPick`) where the form reads them itself (a camera photo too).
 * `face` draws a thumbnail that isn't a picture (a PDF); `onMove` lets a long-press drag change
 * the order (and TalkBack's Move earlier / Move later); `onOpen` opens an item itself (a file)
 * instead of the full-screen photo; `extra`: more ways to add, after the add tile ("Choose files").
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
    onOpen: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    face: @Composable (FormPhotoItem) -> Unit = { FormPhotoFace(it) },
    extra: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val choosing = remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<FormPhotoItem?>(null) }
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val left = max(0, max - items.size)
    val tile = RoundedCornerShape(Theme.boxRadius)
    val camera = CameraPicker.available(context)
    val leftNow by rememberUpdatedState(left)

    fun take(uris: List<Uri>) {
        val usable = uris.take(leftNow)
        if (usable.isEmpty()) return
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

    // PhotosPicker(maxSelectionCount:): several at a time while two or more fit, one when one does.
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max(2, left))) { take(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) take(listOf(uri)) }
    val openCamera = rememberCameraPicker { take(listOf(it)) }
    fun openLibrary() {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (left >= 2) pickMany.launch(request) else pickOne.launch(request)
    }

    // A long-press drag onto another thumbnail moves it there.
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    val itemsNow by rememberUpdatedState(items)

    FlowLayout(spacing = 12.dp, modifier = modifier.semantics { contentDescription = label }) {
        items.forEachIndexed { index, item ->
            val moving = dragging == item.id
            val earlier = items.getOrNull(index - 1)?.id
            val later = items.getOrNull(index + 1)?.id
            val earlierWords = L("Move earlier")
            val laterWords = L("Move later")
            Column(
                Modifier
                    .onGloballyPositioned { bounds[item.id] = it.boundsInRoot() }
                    .zIndex(if (moving) 1f else 0f)
                    .graphicsLayer {
                        if (moving) {
                            val box = bounds[item.id]
                            if (box != null) {
                                translationX = pointer.x - grab.x - box.left
                                translationY = pointer.y - grab.y - box.top
                            }
                            scaleX = 1.04f
                            scaleY = 1.04f
                        }
                    }
                    .then(
                        if (onMove == null || disabled) Modifier else Modifier
                            .pointerInput(item.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { at ->
                                        val box = bounds[item.id]
                                        if (box != null) {
                                            dragging = item.id
                                            grab = at
                                            pointer = box.topLeft + at
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        if (dragging != item.id) return@detectDragGesturesAfterLongPress
                                        change.consume()
                                        pointer += amount
                                        // Moves into the place of the one it is over, as it passes (the web's `rectSortingStrategy`).
                                        val target = itemsNow.firstOrNull { it.id != item.id && bounds[it.id]?.contains(pointer) == true }
                                        if (target != null) onMove(item.id, target.id)
                                    },
                                    onDragEnd = { dragging = null },
                                    onDragCancel = { dragging = null },
                                )
                            }
                            .semantics {
                                customActions = listOfNotNull(
                                    earlier?.let { CustomAccessibilityAction(earlierWords) { onMove(item.id, it); true } },
                                    later?.let { CustomAccessibilityAction(laterWords) { onMove(item.id, it); true } },
                                )
                            }
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box {
                    val words = item.caption ?: "$label ${index + 1}"
                    Box(
                        Modifier
                            .size(88.dp)
                            .graphicsLayer { alpha = if (item.dimmed) 0.4f else 1f }
                            .clip(tile)
                            .background(Theme.surfaceMuted)
                            .border(Theme.borderWidth, Theme.borderSoft, tile)
                            .plainButton(label = words) {
                                if (onOpen != null) onOpen(item.id) else if (item.image != null || item.url != null) opened = item
                            },
                        contentAlignment = Alignment.Center,
                    ) { face(item) }
                    if (item.busy) {
                        Box(Modifier.size(88.dp).background(Theme.surface.copy(alpha = 0.55f), tile), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = Theme.blue, strokeWidth = 2.dp)
                        }
                    }
                    item.place?.let { place ->
                        Box(
                            Modifier.align(Alignment.BottomStart).padding(5.dp).size(22.dp).background(Theme.inkStrong, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Text("$place", style = brandText(11, FontWeight.ExtraBold), color = Theme.surface) }
                    }
                    if (!item.busy && !disabled) {
                        CornerButton(
                            icon = item.removeIcon,
                            label = item.removeLabel ?: LF("Remove photo %d", index + 1),
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp),
                        ) { onRemove(item.id) }
                    }
                }
                item.caption?.let {
                    Text(it, style = Theme.text(11, FontWeight.Bold), color = Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(88.dp))
                }
            }
        }
        if (!disabled && left > 0) {
            val busy = adding || loading
            Box {
                Column(
                    Modifier
                        .size(88.dp)
                        .background(Theme.wash(shownHue.color, 10.0), tile)
                        .dashedBorder(Theme.borderWidth, Theme.mix(shownHue.color, 70.0, Theme.borderSoft), Theme.boxRadius, 5.dp, 4.dp)
                        .plainButton(enabled = !busy) { if (camera) choosing.value = true else openLibrary() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = shownHue.ink, strokeWidth = 2.dp)
                    } else {
                        Glyph("image-plus", 20.dp, tint = shownHue.ink)
                    }
                    Text(L("Add a photo"), style = Theme.text(12, FontWeight.Bold), color = Theme.inkStrong, textAlign = TextAlign.Center)
                    Text(LF("%d of %d", items.size, max), style = Theme.text(12, FontWeight.SemiBold).monospacedDigit(), color = Theme.inkSoft)
                }
                Box(Modifier.align(Alignment.BottomStart)) {
                    AppMenu(label = { Box(Modifier.size(0.dp)) }, expanded = choosing) {
                        item(L("Choose from library"), icon = "images") { openLibrary() }
                        item(L("Take a photo"), icon = "camera") { openCamera() }
                    }
                }
            }
        }
        extra?.invoke()
    }
    opened?.let { item -> FormPhotoViewer(item) { opened = null } }
}

/** A thumbnail's picture: its image, else its URL. */
@Composable
fun FormPhotoFace(item: FormPhotoItem) {
    val image = item.image
    val url = APIConfig.assetURL(item.url)
    when {
        image != null -> Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        url != null -> SubcomposeAsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = Theme.inkSoft, strokeWidth = 2.dp) } },
        )
    }
}

/** A photo whole, on black, with Close. */
@Composable
private fun FormPhotoViewer(item: FormPhotoItem, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val image = item.image
            val url = APIConfig.assetURL(item.url)
            when {
                image != null -> Image(image, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                url != null -> SubcomposeAsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp) } },
                )
            }
            IconCircleButton("x", L("Close"), tint = Color.White, size = 44.dp, bordered = false, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) { onClose() }
        }
    }
}
