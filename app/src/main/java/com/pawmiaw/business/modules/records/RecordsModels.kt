package com.pawmiaw.business.records

import com.pawmiaw.business.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.Request
import java.util.Locale

//
//  RecordsModels.kt (iOS RecordsModels.swift)
//
//  The Records module's shapes (web hooks/use-provider-records.ts,
//  use-provider-follow-ups.ts) and the endpoints the web hooks call:
//  GET/POST /provider-records, GET/PATCH /provider-records/{id},
//  POST …/sign, POST …/discard, attachments, GET/PATCH /provider-follow-ups,
//  POST …/remind, the team (/provider-workspaces/{id}/members) and the
//  record's history (/audit-events).
//

// MARK: - Shapes

@Serializable
data class RecordsActor(
    val id: String? = null,
    val name: String? = null,
    val image: String? = null,
)

@Serializable
data class RecordsMemberRef(
    val id: String? = null,
    val name: String? = null,
)

@Serializable
data class RecordsAttachment(
    val id: String,
    val fileName: String,
    val url: String,
    val mimeType: String? = null,
    val fileSizeBytes: Double? = null,
    val createdAt: String? = null,
) {
    /** A photo opens large; anything else is a document (the web's `isImage`). */
    val isImage: Boolean
        get() {
            val mime = mimeType?.lowercase()
            if (mime != null && mime.isNotEmpty()) return mime.startsWith("image/")
            val lower = fileName.lowercase()
            return listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".heic").any { lower.endsWith(it) }
        }

    /** "PDF", "DOCX": the tile's label for a document. */
    val fileExtension: String
        get() {
            val dot = fileName.lastIndexOf('.')
            if (dot <= 0) return ""
            return fileName.substring(dot + 1).take(4).uppercase()
        }

    /** "240 KB", "1.2 MB". */
    val sizeText: String?
        get() {
            val bytes = fileSizeBytes ?: return null
            if (bytes <= 0) return null
            if (bytes < 1024 * 1024) return "${maxOf(1, swiftRounded(bytes / 1024).toInt())} KB"
            return String.format(Locale.US, "%.1f MB", bytes / (1024 * 1024))
        }
}

/** A record (web `ProviderRecord`). Signed = `active`, shared with a family on PawMiaw. */
@Serializable
data class RecordsRecord(
    val id: String,
    val clinicId: String? = null,
    val appointmentId: String? = null,
    val providerClientId: String,
    val providerClientPetId: String,
    val recordType: String? = null,
    val title: String? = null,
    val summary: String? = null,
    val details: String? = null,
    val internalNote: String? = null,
    val payload: Map<String, JsonElement>? = null,
    val eventAt: String? = null,
    val followUpAt: String? = null,
    val status: String? = null,
    val attachments: List<RecordsAttachment>? = null,
    val clientName: String? = null,
    val clientEmail: String? = null,
    val clientPhone: String? = null,
    val clientHouseholdId: String? = null,
    val clientPhotoUrl: String? = null,
    val petName: String? = null,
    val petSpecies: String? = null,
    val petBreed: String? = null,
    val petSex: String? = null,
    val petBirthDate: String? = null,
    /** Grams. */
    val petWeight: Double? = null,
    val petIsNeutered: Boolean? = null,
    val petMicrochipNumber: String? = null,
    val petPhotoUrl: String? = null,
    val assignedMember: RecordsMemberRef? = null,
    val createdBy: RecordsActor? = null,
    val updatedBy: RecordsActor? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val signedAt: String? = null,
    val signedBy: RecordsActor? = null,
    val amendedAt: String? = null,
    val revision: Int? = null,
    /** The latest signed version: 1 as first signed, 2+ once corrected and signed again; null for a draft. */
    val signedVersion: Int? = null,
) {
    val kind: RecordsKind get() = RecordsKind.of(recordType)
    /** The version everyone reads once a correction was signed (2+); null for version 1 or a draft. */
    val correctedVersion: Int? get() = signedVersion?.takeIf { it > 1 && isSigned }
    /** "versión 2" beside the signed line, once a correction was signed. */
    val versionLabel: String? get() = correctedVersion?.let { LF("version %d", it) }
    val isDraft: Boolean get() = status == "draft"
    val isSigned: Boolean get() = status == "active"
    val files: List<RecordsAttachment> get() = attachments ?: emptyList()
    val titleText: String get() = title.nonEmpty ?: kind.label
    val petText: String get() = petName.nonEmpty ?: "—"
    val clientText: String get() = clientName.nonEmpty ?: "—"
    val onPawMiaw: Boolean get() = clientHouseholdId.nonEmpty != null
    /** Nothing written and nothing attached: the only kind of draft the server lets go (discard). */
    val isEmptyDraft: Boolean
        get() = isDraft && summary.nonEmpty == null && details.nonEmpty == null && internalNote.nonEmpty == null &&
            followUpAt.nonEmpty == null && files.isEmpty() && payload?.values?.any {
                when (it) {
                    JsonNull -> false
                    is JsonPrimitive -> !it.isString || it.content.isNotBlank()
                    is JsonArray -> it.isNotEmpty()
                    is JsonObject -> it.isNotEmpty()
                }
            } != true

    val petFilter: RecordsPetFilter
        get() = RecordsPetFilter(id = providerClientPetId, clientId = providerClientId, name = petText, clientName = clientText, species = petSpecies, photoUrl = petPhotoUrl)

    fun payloadText(key: String): String? {
        val value = payload?.get(key) ?: return null
        return value.string.nonEmpty
    }
}

/** A follow-up (web `ProviderFollowUp`): a recheck, a call, a vaccine due, or a visit's paperwork. */
@Serializable
data class RecordsFollowUp(
    val id: String,
    val providerRecordId: String? = null,
    val providerAppointmentId: String? = null,
    val providerClientId: String,
    val providerClientPetId: String,
    val followUpType: String? = null,
    val title: String? = null,
    val note: String? = null,
    val dueAt: String? = null,
    val status: String? = null,
    val completedAt: String? = null,
    val resolutionType: String? = null,
    val resolutionReason: String? = null,
    val resolvedAt: String? = null,
    val outcomeNote: String? = null,
    val clientName: String? = null,
    val clientPhotoUrl: String? = null,
    val petName: String? = null,
    val petSpecies: String? = null,
    val petBreed: String? = null,
    val petPhotoUrl: String? = null,
    val recordTitle: String? = null,
    val recordType: String? = null,
    val appointmentStartsAt: String? = null,
    val appointmentServiceLabel: String? = null,
    val assignedMember: RecordsMemberRef? = null,
) {
    /** Made from a record. Someone who doesn't read that pet gets neither its title nor the note. */
    val fromRecord: Boolean get() = providerRecordId.nonEmpty != null
    /** Its record opens only for whoever is told its title. */
    val opensRecord: Boolean get() = fromRecord && recordTitle.nonEmpty != null
    /** Still to act on: open, reminded, or put off. */
    val isPending: Boolean get() = (status ?: "open") in listOf("open", "contacted", "snoozed")
    /** A finished visit's paperwork: it closes itself when the note or report exists (docs/visit-paperwork.md). */
    val isVisitPaperwork: Boolean get() = followUpType == "documentation_needed" && providerAppointmentId.nonEmpty != null
    val isOverdue: Boolean get() = isPending && RecordsText.daysUntil(dueAt) < 0

    val petFilter: RecordsPetFilter
        get() = RecordsPetFilter(id = providerClientPetId, clientId = providerClientId, name = petName.nonEmpty ?: "—", clientName = clientName.nonEmpty ?: "—", species = petSpecies, photoUrl = petPhotoUrl)
}

// MARK: - Signed versions (paw-miaw-backend cce7bbd, "Signed corrections")

/** What one signed correction changed, already in the reader's words ("Dosis", "1 tableta", "½ tableta"). */
@Serializable
data class RecordsVersionChange(
    val field: String = "",
    val label: String = "",
    val before: String = "",
    val after: String = "",
    val important: Boolean = false,
) {
    /** "Dosis: 1 tableta → ½ tableta". */
    val line: String get() = "${label.ifBlank { this.field }}: ${before.ifBlank { "—" }} → ${after.ifBlank { "—" }}"
}

/**
 * One signed version of a record (GET /provider-records/{id}/versions, oldest first): who signed
 * it and when, whether its signature holds, its own verify page, and what its correction changed.
 */
@Serializable
data class RecordsVersion(
    val version: Int,
    /** A copy of this version is kept: it opens read-only. */
    val kept: Boolean = false,
    val signedAt: String? = null,
    val signerName: String? = null,
    /** valid · revoked · voided · pending · not_signed. */
    val status: String? = null,
    val verifyCode: String? = null,
    val verifyUrl: String? = null,
    val requestId: String? = null,
    val isThis: Boolean = false,
    /** The latest signed version: what everyone reads. */
    val current: Boolean = false,
    /** Signed before 9 Nov 2026, then corrected without a new signature: its copy was not kept. */
    val correctedUnsigned: Boolean = false,
    /** What this correction changed (empty for version 1). */
    val changes: List<RecordsVersionChange> = emptyList(),
    val important: Boolean = false,
    val familyVisible: Boolean = false,
)

@Serializable
data class RecordsVersionList(val versions: List<RecordsVersion> = emptyList())

/** One kept version as it was signed (GET /provider-records/{id}/versions/{n}): read-only, never the staff note. */
@Serializable
data class RecordsVersionDocument(
    val version: Int,
    val recordType: String? = null,
    val title: String? = null,
    val summary: String? = null,
    val details: String? = null,
    val payload: Map<String, JsonElement>? = null,
    val eventAt: String? = null,
    val followUpAt: String? = null,
    val signedAt: String? = null,
    val signedByName: String? = null,
    val current: Boolean = false,
    val verifyUrl: String? = null,
) {
    /** The version as a record, to read with the record's own pieces (its fields, its kind). */
    fun asRecord(live: RecordsRecord): RecordsRecord = live.copy(
        recordType = recordType ?: live.recordType, title = title, summary = summary, details = details,
        internalNote = null, payload = payload, eventAt = eventAt, followUpAt = followUpAt, attachments = null,
        signedVersion = version,
    )
}

/**
 * A change to a saved record (PATCH /provider-records/{id}). On a signed record a change to what
 * was signed is a correction its author signs in the same step ("Guardar y firmar la corrección"):
 * the body carries `"signCorrection": true`, or the server answers 409
 * `correction_signature_required`. A staff-only change (the internal note, the assignee) makes no
 * new version, flag or not. A signed record never goes back to draft.
 */
object RecordsCorrection {
    /** Saving this record is a correction its author signs. */
    fun signs(record: RecordsRecord?): Boolean = record?.isSigned == true

    /** The PATCH body: the fields, the revision the editor loaded, and on a signed record its signature. */
    fun patchBody(record: RecordsRecord, fields: Map<String, Any?>): LinkedHashMap<String, Any?> =
        patchBody(fields, revision = record.revision, signed = record.isSigned)

    fun patchBody(fields: Map<String, Any?>, revision: Int?, signed: Boolean): LinkedHashMap<String, Any?> {
        val body = LinkedHashMap(fields)
        if (signed && body["status"] == "draft") body.remove("status")
        revision?.let { body["expectedRevision"] = it }
        if (signed) body["signCorrection"] = true
        return body
    }
}

/** The pet a list is narrowed to: enough to name it and open its chart. */
data class RecordsPetFilter(
    val id: String,
    val clientId: String,
    val name: String,
    val clientName: String,
    val species: String?,
    val photoUrl: String?,
)

/** A person on the team, as the assignee pickers and the "whose" filter read them. */
@Serializable
data class RecordsMember(
    val id: String,
    val name: String? = null,
    val displayName: String? = null,
    val email: String? = null,
    val role: String? = null,
    val status: String? = null,
    val isCurrentMember: Boolean? = null,
) {
    val plainName: String get() = name.nonEmpty ?: email.nonEmpty ?: L("Unnamed staff")
    /** "Ana (tú)" for the reader. */
    val label: String get() = if (isCurrentMember == true) LF("%@ (You)", plainName) else plainName
}

@Serializable
data class RecordsClientPet(
    val id: String,
    val petName: String? = null,
    val petSpecies: String? = null,
    val petBreed: String? = null,
    val photoUrl: String? = null,
    val microchipNumber: String? = null,
    val status: String? = null,
)

@Serializable
data class RecordsClient(
    val id: String,
    val ownerName: String? = null,
    val ownerEmail: String? = null,
    val ownerPhone: String? = null,
    val householdId: String? = null,
    val photoUrl: String? = null,
    val petCount: Int? = null,
    val pets: List<RecordsClientPet>? = null,
    val status: String? = null,
) {
    val activePets: List<RecordsClientPet> get() = (pets ?: emptyList()).filter { it.status != "archived" }

    companion object {
        /** A client known only by what a visit says of them. */
        fun named(id: String?, name: String?, householdId: String?, pet: RecordsClientPet?): RecordsClient? {
            val client = id.nonEmpty ?: return null
            return RecordsClient(id = client, ownerName = name, householdId = householdId, pets = listOfNotNull(pet))
        }
    }
}

/** The visit a record was written at (only what the record's page shows). */
@Serializable
data class RecordsAppointment(
    val id: String,
    val serviceLabel: String? = null,
    val status: String? = null,
    val startsAt: String? = null,
    val room: String? = null,
    val assignedMember: RecordsMemberRef? = null,
)

@Serializable
data class RecordsRemindResult(
    val channel: String? = null,
    val message: String? = null,
    val link: String? = null,
    val sentTo: Int? = null,
)

/**
 * A page of a list as this module keeps it: its rows and the server's total. (Not the shared
 * `Page`, so a page can be read in one task and used in another.)
 */
data class RecordsChunk<Item>(
    val items: List<Item>,
    val total: Int?,
    val hasMore: Boolean?,
) {
    constructor(page: Page<Item>) : this(page.items, page.total, page.hasMore)

    val page: Page<Item> get() = Page(items = items, total = total, hasMore = hasMore)
}

// MARK: - Endpoints

object RecordsAPI {
    /** GET /provider-records with the web's filters (null values are dropped). */
    suspend fun records(
        limit: Int, offset: Int,
        status: String? = null, readyToSign: Boolean = false, unfinished: Boolean = false,
        search: String? = null, recordType: String? = null,
        member: String? = null, unassigned: Boolean = false,
        location: String? = null, pet: String? = null, from: String? = null, to: String? = null,
        appointmentId: String? = null,
    ): RecordsChunk<RecordsRecord> {
        val page: Page<RecordsRecord> = API.get("/provider-records", mapOf(
            "limit" to "${minOf(limit, 100)}",
            "offset" to "$offset",
            "status" to status,
            "readyToSign" to if (readyToSign) "true" else null,
            "unfinished" to if (unfinished) "true" else null,
            "search" to search.nonEmpty,
            "recordType" to recordType,
            "assignedOrganizationMemberId" to member,
            "unassigned" to if (unassigned) "true" else null,
            "locationId" to location,
            "providerClientPetId" to pet,
            "from" to from,
            "to" to to,
            "appointmentId" to appointmentId,
        ))
        return RecordsChunk(page)
    }

    /** GET /provider-follow-ups. `to_do` (open or reminded) falls back to `open` on an older server. */
    suspend fun followUps(
        limit: Int, offset: Int,
        status: String = "to_do", kind: String? = null,
        search: String? = null, recordType: String? = null,
        member: String? = null, unassigned: Boolean = false,
        pet: String? = null, record: String? = null,
        dueFrom: String? = null, dueTo: String? = null,
    ): RecordsChunk<RecordsFollowUp> {
        suspend fun fetch(statusParam: String): RecordsChunk<RecordsFollowUp> {
            val page: Page<RecordsFollowUp> = API.get("/provider-follow-ups", mapOf(
                "limit" to "${minOf(limit, 100)}",
                "offset" to "$offset",
                "status" to statusParam,
                "kind" to kind,
                "search" to search.nonEmpty,
                "recordType" to recordType,
                "assignedOrganizationMemberId" to member,
                "unassigned" to if (unassigned) "true" else null,
                "providerClientPetId" to pet,
                "providerRecordId" to record,
                "dueFrom" to dueFrom,
                "dueTo" to dueTo,
            ))
            return RecordsChunk(page)
        }
        return try {
            fetch(status)
        } catch (error: APIError) {
            if (status == "to_do" && error.status == 400) fetch("open") else throw error
        }
    }

    suspend fun record(id: String): RecordsRecord = API.get("/provider-records/$id")

    suspend fun sign(id: String): RecordsRecord? {
        val data = API.data("POST", "/provider-records/$id/sign", emptyMap(), "{}".toByteArray())
        return runCatching { API.json.decodeFromString(RecordsRecord.serializer(), data.toString(Charsets.UTF_8)) }.getOrNull()
    }

    suspend fun discard(id: String) {
        API.send("POST", "/provider-records/$id/discard")
    }

    suspend fun update(id: String, body: Map<String, Any?>): RecordsRecord = API.patch("/provider-records/$id", body)

    /** Every signed version of a record, oldest first, with what each correction changed. */
    suspend fun versions(id: String): List<RecordsVersion> = API.get<RecordsVersionList>("/provider-records/$id/versions").versions

    /** One kept version as it was signed (404 `version_not_kept` when its copy was not kept). */
    suspend fun version(id: String, number: Int): RecordsVersionDocument = API.get("/provider-records/$id/versions/$number")

    suspend fun updateFollowUp(id: String, body: Map<String, Any?>): RecordsFollowUp = API.patch("/provider-follow-ups/$id", body)

    suspend fun remind(id: String, channel: String): RecordsRemindResult {
        val locale = if (LocalizationManager.currentLanguage == AppLanguage.spanish) "es" else "en"
        return API.post("/provider-follow-ups/$id/remind", mapOf("channel" to channel, "locale" to locale))
    }

    suspend fun members(clinicId: String): List<RecordsMember> = API.get("/provider-workspaces/$clinicId/members")

    suspend fun clients(limit: Int, search: String? = null, member: String? = null, unassigned: Boolean = false): RecordsChunk<RecordsClient> {
        val page: Page<RecordsClient> = API.get("/provider-clients", mapOf(
            "limit" to "${minOf(limit, 50)}",
            "offset" to "0",
            "search" to search.nonEmpty,
            "assignedOrganizationMemberId" to member,
            "unassigned" to if (unassigned) "true" else null,
        ))
        return RecordsChunk(page)
    }

    suspend fun client(id: String): RecordsClient = API.get("/provider-clients/$id")

    suspend fun appointment(id: String): RecordsAppointment = API.get("/provider-appointments/$id")

    /** A record's file, signed with the session (the web reads it through its cookie). */
    suspend fun fileData(url: String): ByteArray {
        if (url.startsWith("http")) {
            val builder = runCatching { Request.Builder().url(url) }.getOrNull() ?: throw APIError.offline()
            SessionToken.current?.let { builder.header("Authorization", "Bearer $it") }
            val response = API.execute(builder.get().build())
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val status = response.code
            response.close()
            if (status !in 200..299) throw API.errorFrom(bytes, status)
            return bytes
        }
        val path = if (url.startsWith("/api/")) url.drop(4) else url
        return API.data("GET", path, emptyMap(), null)
    }
}

/** A saved JSON value as the plain value the serializer sends back (an unknown payload entry kept on save). */
fun recordsPlainValue(value: JSONValue): Any? = when (value) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        value.isString -> value.content
        value.booleanOrNull != null -> value.booleanOrNull
        else -> value.doubleOrNull
    }
    is JsonArray -> value.map { recordsPlainValue(it) }
    is JsonObject -> value.mapValues { recordsPlainValue(it.value) }
}

/**
 * A request started now, on the main thread, and read later (`.await()`): several run at once
 * (iOS `Task` on the main actor). A failure reads as null.
 */
fun <T> recordsStart(run: Boolean = true, work: suspend () -> T): Deferred<T?> =
    CoroutineScope(Dispatchers.Main.immediate).async {
        if (!run) return@async null
        try {
            work()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

/** Swift `Double.rounded()`: half away from zero. */
private fun swiftRounded(value: Double): Double = if (value >= 0) Math.floor(value + 0.5) else Math.ceil(value - 0.5)
