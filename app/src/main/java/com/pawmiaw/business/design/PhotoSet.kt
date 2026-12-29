package com.pawmiaw.business

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.UUID

//
//  PhotoSet.kt (iOS PhotoSet.swift)
//
//  Several photos of one thing: a room, a report card, a visit's note (web
//  `photos/photo-set.tsx` and `lib/photo-list.ts`). The first is the cover.
//

object PhotoSet {
    /** At most this many (the server's PHOTO_LIST_MAX). */
    const val MAX = 6

    /** Every photo in order. An older server sends only the first, as `photoUrl`. */
    fun of(photos: List<String>?, first: String?): List<String> = photos ?: listOfNotNull(first.nonEmpty)

    /** Several files of one request, in order. */
    fun files(items: List<PhotoSetItem>): List<API.UploadFile> = items.mapNotNull { it.data }.mapIndexed { index, data ->
        API.UploadFile(field = "photos", fileName = "photo-${index + 1}.jpg", mimeType = "image/jpeg", data = data)
    }

    /**
     * Saves the photos as the form leaves them: new ones up, the ones taken out removed, in order.
     * Nothing is removed before the new ones are safe, unless there is no room for them until it is.
     */
    suspend fun save(
        before: List<String>,
        items: List<PhotoSetItem>,
        add: suspend (List<API.UploadFile>) -> List<String>,
        order: suspend (List<String>) -> List<String>,
    ) {
        val files = files(items)
        var now = before
        if (files.isNotEmpty()) {
            if (before.size + files.size > MAX) now = order(items.mapNotNull { it.url })
            now = add(files)
        }
        val added = ArrayDeque(now.takeLast(files.size))
        val wanted = items.mapNotNull { it.url ?: added.removeFirstOrNull() }
        if (wanted != now) order(wanted)
    }
}

/** A photo of a form: one already saved (`url`), or a new one still to upload (`data`). */
class PhotoSetItem private constructor(val id: String, val url: String?, val data: ByteArray?, val image: ImageBitmap?) {
    constructor(url: String) : this(url, url, null, null)
    constructor(data: ByteArray) : this(UUID.randomUUID().toString(), null, data, decoded(data))
}

private fun decoded(data: ByteArray): ImageBitmap? = runCatching { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }.getOrNull()

/** Up to six photos: open, take out, hold and drag into order. */
@Composable
fun PhotoSetField(items: MutableState<List<PhotoSetItem>>, disabled: Boolean = false) {
    FormPhotos(
        label = L("Photo"),
        items = items.value.map { FormPhotoItem(id = it.id, image = it.image, url = it.url) },
        max = PhotoSet.MAX,
        disabled = disabled,
        onAdd = { added -> items.value += added.take(maxOf(0, PhotoSet.MAX - items.value.size)).map { PhotoSetItem(it) } },
        onRemove = { id -> items.value = items.value.filter { it.id != id } },
        onMove = { from, to ->
            val source = items.value.firstOrNull { it.id == from }
            val target = items.value.firstOrNull { it.id == to }
            if (source != null && target != null) items.value = items.value.moved(source, target)
        },
    )
}

/**
 * The photos of a report card or a note across its whole width: one is large, two or four go in
 * pairs, the rest three to a row. Each opens whole, and swipes to the others in the list (`among`).
 */
@Composable
fun SavedPhotos(urls: List<String>, among: List<String> = urls, height: Dp = 220.dp) {
    if (urls.isEmpty()) return
    val rows = when (urls.size) {
        1, 2, 3 -> listOf(urls)
        4, 5 -> listOf(urls.take(2), urls.drop(2))
        else -> urls.chunked(3)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (url in row) {
                    PhotoThumb(url, among = among, modifier = Modifier.weight(1f)) {
                        PhotoPicture(
                            url = url, fills = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (urls.size == 1) height else if (row.size == 2) height * 0.75f else height * 0.55f)
                                .background(Theme.surfaceMuted),
                        )
                    }
                }
            }
        }
    }
}
