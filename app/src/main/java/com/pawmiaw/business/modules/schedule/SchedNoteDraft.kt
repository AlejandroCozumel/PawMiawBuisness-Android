package com.pawmiaw.business.schedule

import com.pawmiaw.business.services.SvcDeviceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

//
//  SchedNoteDraft.kt (iOS SchedNoteDraft.swift)
//
//  What someone writes in a visit's note, kept on this phone until the server has exactly
//  that text: a server that doesn't answer, or the app closing in the seconds before it
//  saves itself, loses nothing. Kept per business, person and visit, in the same place as
//  Domicilio's (the app's no-backup folder), and dropped at sign-out.
//

@Serializable
data class SchedNoteText(
    val details: String = "",
    val summary: String = "",
    val internalNote: String = "",
) {
    /** Whether the findings or the family's summary differ: on a signed note, a correction its author signs. */
    fun corrects(base: SchedNoteText): Boolean =
        details.trim() != base.details.trim() || summary.trim() != base.summary.trim()

    val isEmpty: Boolean get() = listOf(details, summary, internalNote).all { it.isBlank() }

    /** The same words: the server trims what it keeps. */
    fun same(other: SchedNoteText): Boolean =
        details.trim() == other.details.trim() && summary.trim() == other.summary.trim() && internalNote.trim() == other.internalNote.trim()

    /** The three boxes as one text, to paste somewhere else. */
    val joined: String get() = listOf(details, summary, internalNote).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
}

@Serializable
data class SchedNoteDraft(
    /** What was written and not confirmed yet (null: nothing waits). */
    val text: SchedNoteText? = null,
    /** The note and revision it was written over (null and 0: there was none). */
    val recordId: String? = null,
    val revision: Int = 0,
    /**
     * The last text a save sent. When the server's note says exactly this, the save arrived and
     * only its answer was lost: the note didn't change under anyone.
     */
    val sent: SchedNoteText? = null,
    /** Text that could not go on the note because someone else had changed it: kept to be copied. */
    val aside: SchedNoteText? = null,
) {
    /** Where what is kept stands against the note the server has now. */
    enum class Fit { saved, current, changed }

    fun fit(serverId: String?, serverRevision: Int, server: SchedNoteText): Fit {
        if (text == null || text.same(server)) return Fit.saved
        if (recordId == serverId && (serverId == null || revision == serverRevision)) return Fit.current
        // Nothing is written in the one that is there: nobody's words are covered.
        if (recordId == null && server.isEmpty) return Fit.current
        if (sent != null && serverId != null && (recordId == null || recordId == serverId) && sent.same(server)) return Fit.current
        return Fit.changed
    }

    /** With `words` kept to be copied (under any kept before) and nothing waiting. */
    fun settingAside(words: SchedNoteText): SchedNoteDraft {
        val kept = when {
            words.isEmpty -> aside
            aside != null && !aside.same(words) -> SchedNoteText(details = aside.joined + "\n\n" + words.joined)
            else -> words
        }
        return copy(text = null, sent = null, aside = kept)
    }

    /** Where drafts are kept; the tests bring their own. */
    interface Store {
        fun read(name: String): ByteArray?
        fun write(name: String, data: ByteArray?)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        var store: Store = object : Store {
            override fun read(name: String) = SvcDeviceStore.read(name)
            override fun write(name: String, data: ByteArray?) = SvcDeviceStore.write(name, data)
        }

        /** Saves outlive the page (and any typing): leaving never cancels one on its way. */
        val saves = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        fun key(clinicId: String?, userId: String?, appointmentId: String): String? =
            if (clinicId == null || userId == null) null else "note.v1.$clinicId.$userId.$appointmentId"

        /**
         * The key while its own writer is the one signed in, else null: nothing is kept after they
         * sign out, not even by a save still on its way once someone else has signed in.
         */
        fun keyOf(writer: String?, signedIn: String?, key: String?): String? =
            key.takeIf { writer != null && writer == signedIn }

        fun read(key: String?): SchedNoteDraft? {
            val data = key?.let { store.read(it) } ?: return null
            return runCatching { json.decodeFromString(serializer(), data.toString(Charsets.UTF_8)) }.getOrNull()
        }

        fun write(draft: SchedNoteDraft, key: String?) {
            if (key == null) return
            store.write(key, if (draft.text == null && draft.aside == null) null else json.encodeToString(serializer(), draft).toByteArray())
        }
    }
}
