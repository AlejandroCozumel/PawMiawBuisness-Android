package com.pawmiaw.business.records

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import com.pawmiaw.business.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

//
//  RecordsRecordSheet.kt (iOS RecordsRecordSheet.swift)
//
//  Add or edit a record (web provider-record-sheet.tsx): choose the client and
//  the pet, the kind of record, then write it — its title, the kind's own
//  fields, the date, who it is assigned to, the family's summary, a follow-up
//  date (the next dose for a vaccine or a dewormer), the details, photos and
//  PDFs (up to 6, 10 MB each, dragged into the order they upload in), and the
//  staff-only note. Someone who signs saves it signed; anyone else saves a
//  draft that waits for a signature. Opened from another screen
//  (`RecordsRecordSheet(context = …)`), the client, pet, visit and type it
//  hands in are already chosen and their steps skipped.
//

/** A photo or a document picked on this device, waiting for the record to be saved. */
class RecordsPickedFile(
    val name: String,
    val mime: String,
    val data: ByteArray,
    val preview: ImageBitmap? = null,
) {
    val id: UUID = UUID.randomUUID()
}

/**
 * What a new record starts from, handed in by the screen that asks (web provider-record-sheet.tsx
 * `fixedProviderClientId`, `fixedProviderClientPetId`, `linkedAppointmentId`, `fixedRecordType`,
 * `initialAssignedOrganizationMemberId`). A client and its pet together skip "Client + pet"; a type skips
 * "Record type"; the visit is saved with the record.
 */
data class RecordsSheetContext(
    val clientId: String? = null,
    val petId: String? = null,
    val appointmentId: String? = null,
    val kind: RecordsKind? = null,
    val assigneeId: String? = null,
    /** Who they are, from the visit: used when the client's own page doesn't open for this person. */
    val known: RecordsClient? = null,
) {
    companion object {
        /** The web's record type key ("vaccination", "vet_visit"…), and the names other screens may use for one. */
        fun kind(raw: String?): RecordsKind? {
            val key = raw?.trim()?.lowercase()?.replace("-", "_").nonEmpty ?: return null
            RecordsKind.fromRaw(key)?.let { return it }
            return when (key) {
                "vaccine", "vaccines" -> RecordsKind.vaccination
                "visit", "consultation", "consult", "exam" -> RecordsKind.vetVisit
                "dewormer", "deworm" -> RecordsKind.deworming
                "medicine", "medicines", "prescription", "treatment" -> RecordsKind.medication
                "lab", "labs", "lab_results", "result" -> RecordsKind.labResult
                "weight", "weigh_in" -> RecordsKind.weightCheck
                "diagnoses", "problem" -> RecordsKind.diagnosis
                "allergies" -> RecordsKind.allergy
                "notes" -> RecordsKind.note
                else -> null
            }
        }
    }
}

/** Add or edit a record (`record` null: a new one). */
@Composable
fun RecordsRecordSheet(
    record: RecordsRecord?,
    members: List<RecordsMember>,
    access: RecordsAccess,
    modifier: Modifier = Modifier,
    onSaved: ((RecordsRecord) -> Unit)? = null,
) {
    RecordsRecordSheetBody(record, RecordsSheetContext(), members, access, onSaved, modifier)
}

/** A new record with what the asking screen knows already chosen. */
@Composable
fun RecordsRecordSheet(
    context: RecordsSheetContext,
    members: List<RecordsMember>,
    access: RecordsAccess,
    modifier: Modifier = Modifier,
    onSaved: ((RecordsRecord) -> Unit)? = null,
) {
    RecordsRecordSheetBody(null, context, members, access, onSaved, modifier)
}

private enum class RecordsSheetStep { selection, type, details }

/** Images and PDFs, up to 6 files of 10 MB each. */
private const val recordsMaxFiles = 6
private const val recordsMaxBytes = 10 * 1024 * 1024
private val recordsAllowedMimes = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "application/pdf")

/** What the sheet opens with, worked out once (iOS `init`). */
private class RecordsSheetStart(record: RecordsRecord?, context: RecordsSheetContext, members: List<RecordsMember>, access: RecordsAccess) {
    val handedClient = if (record == null) context.clientId.nonEmpty else null
    val handedPet = if (record == null) context.petId.nonEmpty else null
    val linkedAppointmentId = if (record == null) context.appointmentId.nonEmpty else null
    val fixedContext = handedClient != null && handedPet != null
    val fixedType = record == null && context.kind != null
    val initialClientId = record?.providerClientId ?: handedClient ?: ""
    val kind = record?.kind ?: context.kind ?: RecordsKind.vetVisit
    val values: Map<String, String> = run {
        val result = LinkedHashMap<String, String>()
        for (field in kind.fields) {
            val saved = record?.payload?.get(field.key)
            if (saved != null && !saved.isNull) {
                val primitive = saved as? kotlinx.serialization.json.JsonPrimitive
                val number = primitive?.takeIf { !it.isString }?.content?.toDoubleOrNull()
                val flag = primitive?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()
                result[field.key] = when {
                    // Typed back as written, never with the locale's grouping ("1,500" would read as 1.5).
                    number != null -> if (number == Math.rint(number) && Math.abs(number) < 1e15) number.toLong().toString() else number.toString()
                    flag != null -> if (flag) "true" else "false"
                    else -> primitive?.takeIf { it.isString }?.content ?: ""
                }
            } else {
                result[field.key] = kind.defaultValue(field.key)
            }
        }
        result
    }
    val current = members.firstOrNull { it.isCurrentMember == true }?.id
    val firstStep = when {
        record != null -> RecordsSheetStep.details
        handedClient != null && handedPet != null -> if (context.kind != null) RecordsSheetStep.details else RecordsSheetStep.type
        else -> RecordsSheetStep.selection
    }
    val clientId = record?.providerClientId ?: handedClient ?: ""
    val petId = record?.providerClientPetId ?: handedPet ?: ""
    val eventDate: Instant? = DateText.parse(record?.eventAt) ?: Instant.now()
    val followUpDate: Instant? = DateText.parse(record?.followUpAt)
    // Someone who works alone is the one responsible; without "anyone", it is the reader.
    val assignee: String = run {
        val handedAssignee = context.assigneeId?.let { id -> if (members.any { it.id == id }) id else null }
        record?.assignedMember?.id ?: handedAssignee ?: (if (access.assignAnyone) (if (members.size == 1) current else null) else current) ?: ""
    }
}

@Composable
private fun RecordsRecordSheetBody(
    record: RecordsRecord?,
    context: RecordsSheetContext,
    members: List<RecordsMember>,
    access: RecordsAccess,
    onSaved: ((RecordsRecord) -> Unit)?,
    modifier: Modifier,
) {
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    val androidContext = LocalContext.current
    val form = remember { FormState() }
    val start = remember { RecordsSheetStart(record, context, members, access) }

    var step by remember { mutableStateOf(start.firstStep) }
    var clientId by remember { mutableStateOf(start.clientId) }
    var petId by remember { mutableStateOf(start.petId) }
    var client by remember { mutableStateOf<RecordsClient?>(null) }
    var kind by remember { mutableStateOf(start.kind) }
    var title by remember { mutableStateOf(record?.title ?: "") }
    val summary = remember { mutableStateOf(record?.summary ?: "") }
    val details = remember { mutableStateOf(record?.details ?: "") }
    val internalNote = remember { mutableStateOf(record?.internalNote ?: "") }
    var values by remember { mutableStateOf(start.values) }
    val eventDate = remember { mutableStateOf(start.eventDate) }
    val followUpDate = remember { mutableStateOf(start.followUpDate) }
    var assignee by remember { mutableStateOf(start.assignee) }
    var newFiles by remember { mutableStateOf<List<RecordsPickedFile>>(emptyList()) }
    var removedSaved by remember { mutableStateOf<Set<String>>(emptySet()) }
    var saving by remember { mutableStateOf(false) }
    /** The picked file being dragged into a new place. */

    val zone = Workspace.shared.timeZone
    val isEditing = record != null
    /** A signed record's save is a correction its author signs in the same step (a new signed version). */
    val correcting = RecordsCorrection.signs(record)
    val currentMember = members.firstOrNull { it.isCurrentMember == true }
    val stepOrder: List<RecordsSheetStep> =
        if (isEditing) listOf(RecordsSheetStep.details)
        else (if (start.fixedContext) emptyList() else listOf(RecordsSheetStep.selection)) +
            (if (start.fixedType) emptyList() else listOf(RecordsSheetStep.type)) + listOf(RecordsSheetStep.details)
    val initialStep = stepOrder.firstOrNull() ?: RecordsSheetStep.details
    val previousStep: RecordsSheetStep? = stepOrder.indexOf(step).let { index -> if (index > 0) stepOrder[index - 1] else null }
    val chosenPet = client?.pets?.firstOrNull { it.id == petId }

    /**
     * Anything at all changed since the sheet opened (the written parts, the kind's fields, the
     * days, the assignee, the files): a signed record saved with none of it changed is no correction.
     */
    fun hasChanges(): Boolean {
        val saved = record ?: return true
        if (newFiles.isNotEmpty() || removedSaved.isNotEmpty()) return true
        fun differs(now: String, was: String?) = now.nonEmpty != was.nonEmpty
        if (differs(title, saved.title) || differs(summary.value, saved.summary) || differs(details.value, saved.details) || differs(internalNote.value, saved.internalNote)) return true
        if (values.mapValues { it.value.trim() } != start.values.mapValues { it.value.trim() }) return true
        if (assignee != start.assignee) return true
        fun day(date: Instant?) = date?.atZone(zone)?.toLocalDate()
        if (day(eventDate.value) != day(DateText.parse(saved.eventAt))) return true
        if (day(followUpDate.value) != day(DateText.parse(saved.followUpAt))) return true
        return false
    }

    val isDirty: Boolean = run {
        if (newFiles.isNotEmpty() || removedSaved.isNotEmpty()) return@run true
        if (record != null) {
            return@run title != (record.title ?: "") || summary.value != (record.summary ?: "") || details.value != (record.details ?: "") ||
                internalNote.value != (record.internalNote ?: "")
        }
        clientId != start.initialClientId || step != initialStep || title.isNotEmpty() ||
            summary.value.isNotEmpty() || details.value.isNotEmpty() || internalNote.value.isNotEmpty()
    }

    val primaryTitle = when (step) {
        RecordsSheetStep.selection, RecordsSheetStep.type -> L("Continue")
        RecordsSheetStep.details -> if (correcting) L("Save and sign the correction") else if (isEditing) L("Save record") else L("Add record")
    }

    // A client handed in by id is read once (its name and pets); with one pet, that pet.
    LaunchedEffect(Unit) {
        if (record != null || client != null || clientId.isEmpty()) return@LaunchedEffect
        val wanted = clientId
        val loaded = recordsStart { RecordsAPI.client(wanted) }.await() ?: context.known ?: return@LaunchedEffect
        if (loaded.id != clientId) return@LaunchedEffect
        client = loaded
        if (petId.isEmpty() && loaded.activePets.size == 1) petId = loaded.activePets[0].id
    }

    // MARK: Steps

    fun stepIcon(step: RecordsSheetStep): String = when (step) {
        RecordsSheetStep.selection -> "user-round"
        RecordsSheetStep.type -> "clipboard-list"
        RecordsSheetStep.details -> "file-text"
    }

    fun stepLabel(step: RecordsSheetStep): String = when (step) {
        RecordsSheetStep.selection -> L("Client + pet")
        RecordsSheetStep.type -> L("Record type")
        RecordsSheetStep.details -> L("Record@one")
    }

    // MARK: Kind

    fun choose(next: RecordsKind) {
        if (next != kind) {
            kind = next
            val fresh = LinkedHashMap<String, String>()
            for (field in next.fields) fresh[field.key] = next.defaultValue(field.key)
            val nameKey = next.titleNamesField
            val typed = title.nonEmpty
            if (nameKey != null && typed != null) fresh[nameKey] = typed
            values = fresh
        }
        // A short beat on the chosen card before the record slides in, as the web's confirm blink.
        scope.launch { delay(220); step = RecordsSheetStep.details }
    }

    // MARK: The record's bindings

    val titleBinding = stateOf({ title }, { next ->
        // The name field follows the title until it's typed apart from it.
        val nameKey = kind.titleNamesField
        if (nameKey != null) {
            val current = values[nameKey] ?: ""
            if (current.isEmpty() || current == title) values = values + (nameKey to next)
        }
        title = next
    })

    fun value(key: String) = stateOf({ values[key] ?: "" }, { values = values + (key to it); form.clear("field.$key") })

    fun dayValue(key: String) = stateOf<Instant?>(
        { DateText.parse(values[key]) },
        { values = values + (key to (it?.let { day -> DateText.dayKey(day) } ?: "")); form.clear("field.$key") },
    )

    // MARK: Files

    val savedFiles: List<RecordsAttachment> = record?.files ?: emptyList()
    fun usedSlots(): Int = savedFiles.count { !removedSaved.contains(it.id) } + newFiles.size

    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val problems = mutableListOf<String>()
            for ((offset, uri) in uris.withIndex()) {
                if (usedSlots() >= recordsMaxFiles) {
                    problems.add(LF("Only %d fit: %d were left out.", recordsMaxFiles, uris.size - offset))
                    break
                }
                val data = readBytes(androidContext, uri)
                if (data == null) {
                    problems.add(LF("%@ couldn’t be prepared.", L("Photo")))
                    continue
                }
                val mime = androidContext.contentResolver.getType(uri)?.lowercase() ?: "image/jpeg"
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
                val name = "${L("Photo")}-${newFiles.size + 1}.$ext"
                if (!recordsAllowedMimes.contains(mime)) {
                    problems.add(LF("%@ isn’t a supported file.", name))
                    continue
                }
                if (data.size > recordsMaxBytes) {
                    problems.add(LF("%@ is over %@.", name, "10 MB"))
                    continue
                }
                newFiles = newFiles + RecordsPickedFile(name = name, mime = mime, data = data, preview = decodePreview(data))
            }
            problems.firstOrNull()?.let { Toast.error(it) }
        }
    }

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val problems = mutableListOf<String>()
            for ((offset, uri) in uris.withIndex()) {
                if (usedSlots() >= recordsMaxFiles) {
                    problems.add(LF("Only %d fit: %d were left out.", recordsMaxFiles, uris.size - offset))
                    break
                }
                val name = displayName(androidContext, uri)
                val ext = name.substringAfterLast('.', "").lowercase()
                val mime = (if (ext.isNotEmpty()) MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) else null)
                    ?: androidContext.contentResolver.getType(uri)?.lowercase()
                    ?: "application/octet-stream"
                if (!recordsAllowedMimes.contains(mime)) {
                    problems.add(LF("%@ isn’t a supported file.", name))
                    continue
                }
                val data = readBytes(androidContext, uri)
                if (data == null) {
                    problems.add(LF("%@ couldn’t be prepared.", name))
                    continue
                }
                if (data.size > recordsMaxBytes) {
                    problems.add(LF("%@ is over %@.", name, "10 MB"))
                    continue
                }
                newFiles = newFiles + RecordsPickedFile(name = name, mime = mime, data = data, preview = if (mime.startsWith("image/")) decodePreview(data) else null)
            }
            problems.firstOrNull()?.let { Toast.error(it) }
        }
    }

    val importFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> addFiles(uris) }

    // MARK: Saving

    fun checkSelection(): Boolean = form.check(listOf(
        "client" to (if (clientId.isEmpty()) L("Choose the client first.") else null),
        "pet" to (if (petId.isEmpty()) L("Choose the pet first.") else null),
    ))

    /** Noon of that day on the business's clock (a record saved with only its day). */
    fun noon(date: Instant): String = DateText.iso(date.atZone(zone).toLocalDate().atStartOfDay(zone).plusHours(12).toInstant())

    fun save() {
        if (clientId.isEmpty() || petId.isEmpty()) {
            if (!isEditing && stepOrder.contains(RecordsSheetStep.selection)) step = RecordsSheetStep.selection
            checkSelection()
            return
        }
        val today = LocalDate.now(zone)
        val rules = mutableListOf<Pair<String, String?>>("title" to (if (title.nonEmpty == null) L("Title is required.") else null))
        for (field in kind.fields) {
            if (!field.isShown(values)) continue
            val text = values[field.key]?.trim() ?: ""
            var message: String? = null
            if (field.isRequired(values) && text.isEmpty()) {
                message = if (field.key == "weight_kg") L("Weight is required for a weight check.") else LF("%@ is required.", L(field.label))
            }
            rules.add("field.${field.key}" to message)
        }
        val event = eventDate.value
        val eventMessage: String? = when {
            event == null -> LF("%@ is required.", kind.eventDateLabel)
            event.atZone(zone).toLocalDate() > today -> LF("%@ cannot be in the future.", kind.eventDateLabel)
            else -> null
        }
        rules.add("eventDate" to eventMessage)
        rules.add("assignee" to (if (access.assignAnyone && members.isNotEmpty() && assignee.isEmpty()) L("Assignee is required.") else null))
        val followUp = followUpDate.value
        if (followUp != null && followUp.atZone(zone).toLocalDate() < today) {
            rules.add("followUpDate" to L("Follow-up date cannot be in the past."))
        }
        if (!form.check(rules) || event == null) return
        // A signed record saved as it was: no correction to sign.
        if (correcting && !hasChanges()) {
            dismiss()
            return
        }

        // Saved fields this kind doesn't ask for stay as they were.
        val payload = LinkedHashMap<String, Any?>()
        record?.payload?.let { saved ->
            val known = kind.fields.map { it.key }.toSet()
            for ((key, entry) in saved) if (!known.contains(key)) payload[key] = recordsPlainValue(entry)
        }
        for (field in kind.fields) {
            if (!field.isShown(values)) continue
            val text = values[field.key]?.trim() ?: ""
            if (text.isEmpty()) continue
            // A correction says only what was changed: a field the signed record never had, still at
            // the form's default, stays out (else it would read as a change the family is told about).
            if (correcting && record?.payload?.get(field.key).isNull && text == kind.defaultValue(field.key)) continue
            val number = if (field.input == RecordsField.Input.number) text.replace(",", ".").toDoubleOrNull()?.takeIf { it.isFinite() } else null
            payload[field.key] = number ?: text
        }

        val body = linkedMapOf<String, Any?>(
            "providerClientId" to clientId,
            "providerClientPetId" to petId,
            "recordType" to kind.rawValue,
            "title" to title.trim(),
            "summary" to summary.value.nonEmpty,
            "details" to details.value.nonEmpty,
            "internalNote" to internalNote.value.nonEmpty,
            "payload" to (if (payload.isEmpty()) null else payload),
            "eventAt" to noon(event),
            "eventDate" to DateText.dayKey(event),
            "followUpAt" to followUp?.let { noon(it) },
            "followUpDate" to followUp?.let { DateText.dayKey(it) },
        )
        val assigneeId = if (access.assignAnyone) assignee.nonEmpty else (record?.assignedMember?.id ?: currentMember?.id)
        if (assigneeId != null) body["assignedOrganizationMemberId"] = assigneeId
        val request: Map<String, Any?> = if (record != null) {
            record.appointmentId.nonEmpty?.let { body["appointmentId"] = it }
            // The revision it was opened at and, on a signed record, the signature on the correction.
            RecordsCorrection.patchBody(record, body)
        } else {
            // Written at a visit when one was handed in; otherwise none.
            body["appointmentId"] = start.linkedAppointmentId
            body
        }

        val removed = removedSaved.toList()
        val added = newFiles
        saving = true
        scope.launch {
            try {
                var saved: RecordsRecord
                try {
                    saved = if (record != null) API.patch("/provider-records/${record.id}", request) else API.post("/provider-records", request)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val known = mapOf(
                        "title" to "title", "summary" to "summary", "details" to "details", "internalNote" to "internalNote",
                        "eventAt" to "eventDate", "eventDate" to "eventDate", "followUpAt" to "followUpDate", "followUpDate" to "followUpDate",
                        "assignedOrganizationMemberId" to "assignee", "providerClientId" to "client", "providerClientPetId" to "pet",
                    )
                    if (form.apply(e, known) && !isEditing && stepOrder.contains(RecordsSheetStep.selection) &&
                        (form.error("client") != null || form.error("pet") != null)
                    ) {
                        step = RecordsSheetStep.selection
                    }
                    return@launch
                }

                // Files after the record: removed ones first, then the new ones in the order they were arranged.
                try {
                    for (id in removed) {
                        API.send("DELETE", "/provider-records/${saved.id}/attachments/$id")
                    }
                    for (file in added) {
                        API.upload<RecordsAttachment>("/provider-records/${saved.id}/attachments", fileName = file.name, mimeType = file.mime, fileData = file.data)
                    }
                    if (removed.isNotEmpty() || added.isNotEmpty()) {
                        val savedId = saved.id
                        recordsStart { RecordsAPI.record(savedId) }.await()?.let { saved = it }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The record is saved: saving again would write it twice. Say so, and close.
                    Toast.error("${L("Saved, but a file could not be added. Open the record to try again.")} ${errorText(e)}")
                    announceDataChanged()
                    onSaved?.invoke(saved)
                    dismiss()
                    return@launch
                }

                if (record != null && correcting) {
                    // A new signed version when what was signed changed; a staff-only change signs nothing.
                    val corrected = (saved.signedVersion ?: 0) > (record.signedVersion ?: 0)
                    Toast.show(if (corrected) LF("Correction signed: version %d.", saved.signedVersion ?: 2) else L("Record updated."))
                } else if (isEditing) {
                    Toast.show(L("Record updated."))
                } else {
                    Toast.show(if (saved.isDraft) L("Saved as a draft. It waits for a signature.") else L("Record created."))
                }
                announceDataChanged()
                onSaved?.invoke(saved)
                dismiss()
            } finally {
                saving = false
            }
        }
    }

    fun primary() {
        when (step) {
            RecordsSheetStep.selection -> {
                if (!checkSelection()) return
                step = RecordsSheetStep.type
            }
            RecordsSheetStep.type -> step = RecordsSheetStep.details
            RecordsSheetStep.details -> save()
        }
    }

    // MARK: The pieces

    @Composable
    fun SelectionStep() {
        // The one client-and-pet picker (search from 2 letters, 20 at a time, the chosen one on top);
        // a vet who sees only their own clients searches only those. Each pet shows its chip.
        ClientPetPicker(
            client = stateOf({ client?.let { RecordsClientBridge.picked(it) } }, { picked ->
                client = picked?.let { RecordsClientBridge.records(it) }
                clientId = picked?.id ?: ""
            }),
            petIds = stateOf({ if (petId.isEmpty()) emptyList() else listOf(petId) }, { petId = it.firstOrNull() ?: "" }),
            pets = ClientPetPicker.Pets.one,
            petRequired = true,
            key = "client",
            petKey = "pet",
            form = form,
            assignedMemberId = if (access.assignAnyone) null else currentMember?.id,
            petNote = { pet -> pet.microchipNumber.nonEmpty?.let { LF("Chip %@", it) to false } },
        )
    }

    @Composable
    fun TypeStep() {
        FormFlow {
            FormBlock(question = FormQuestion.what, title = L("Choose record type"), hint = L("Pick the kind of provider-side medical history entry you want to save.")) {
                // The web's option cards: each kind with its icon.
                OptionCards(
                    options = RecordsKind.allCases.map { OptionCard(it, title = it.formLabel, description = it.summaryText, icon = it.systemImage, hue = FormQuestion.what.hue) },
                    selection = stateOf<RecordsKind>({ kind }, { choose(it) }),
                )
            }
        }
    }

    @Composable
    fun FieldView(field: RecordsField) {
        val required = field.isRequired(values)
        val key = "field.${field.key}"
        val hint = field.helper?.let { L(it) }
        when (field.input) {
            RecordsField.Input.text ->
                PMTextField(L(field.label), text = value(field.key), key = key, form = form, prompt = L(field.placeholder), hint = hint, required = required, icon = "pen-line")
            RecordsField.Input.number ->
                PMTextField(L(field.label), text = value(field.key), key = key, form = form, prompt = L(field.placeholder), hint = hint, keyboard = KeyboardType.Decimal, required = required, icon = "pen-line")
            RecordsField.Input.date ->
                OptionalDateField(label = L(field.label), date = dayValue(field.key), placeholder = L(field.placeholder), key = key, form = form, hint = hint, optional = false, required = required, icon = "calendar-days")
            RecordsField.Input.select ->
                MenuField(
                    label = L(field.label),
                    options = menuOptions(field),
                    selection = value(field.key),
                    key = key,
                    form = form,
                    required = required,
                    icon = "list-checks",
                    hint = hint,
                )
        }
    }

    @Composable
    fun NextDosePick(label: String, add: (java.time.ZonedDateTime) -> java.time.ZonedDateTime) {
        Text(
            label,
            style = Theme.text(13, FontWeight.Bold),
            color = Theme.inkStrong,
            modifier = Modifier
                .plainButton {
                    val base = eventDate.value ?: Instant.now()
                    followUpDate.value = add(base.atZone(zone)).toInstant()
                    form.clear("followUpDate")
                }
                .height(32.dp)
                .border(Theme.borderWidth, Theme.borderSoft, CircleShape)
                .padding(horizontal = 12.dp)
                .wrapContentHeight(Alignment.CenterVertically),
        )
    }

    @Composable
    fun AssigneeField() {
        if (access.assignAnyone && members.isNotEmpty()) {
            // The reader reads "Ana (You)" once (web provider-record-sheet: `{name} (You)`).
            val options = listOf("" to L("Choose assignee")) + members.map { member ->
                member.id to (if (member.isCurrentMember == true) LF("%@ (You)", member.plainName) else member.label)
            }
            MenuField(
                label = L("Assignee"),
                options = options,
                selection = stateOf({ assignee }, { assignee = it; form.clear("assignee") }),
                key = "assignee",
                form = form,
                required = true,
                icon = "user-round",
            )
        } else {
            FormField(label = L("Assignee"), key = "assignee", form = form, required = true, icon = "user-round", below = true) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(Theme.surfaceMuted, RoundedCornerShape(Theme.fieldRadius))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        currentMember?.let { LF("%@ (You)", it.plainName) } ?: L("You"),
                        style = Theme.text(15, FontWeight.SemiBold),
                        color = Theme.inkStrong,
                    )
                }
            }
        }
    }

    @Composable
    fun Attachments() {
        val removedCount = savedFiles.count { removedSaved.contains(it.id) }
        val limits = "${L("Images and PDFs")} · ${LF("up to %@ each", "10 MB")}"
        // Saved files ("s:…") and new ones ("n:…") as the gallery's items.
        val items = savedFiles.map { file ->
            val removed = removedSaved.contains(file.id)
            FormPhotoItem(
                id = "s:${file.id}", dimmed = removed, caption = if (removed) L("Removed on save") else file.fileName,
                removeIcon = if (removed) "undo-2" else "x",
                removeLabel = if (removed) LF("Keep %@", file.fileName) else LF("Remove %@@file", file.fileName),
            )
        } + newFiles.mapIndexed { index, file ->
            FormPhotoItem(
                id = "n:${file.id}", image = file.preview, caption = file.name, place = if (newFiles.size > 1) index + 1 else null,
                removeLabel = LF("Remove %@@file", file.name),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // The form kit's gallery: saved files (× marks one to go, ↶ keeps it), then the new ones in
            // their upload order (a long-press drag moves one), then the add tile and "Choose files".
            FormPhotos(
                label = L("Files"),
                items = items,
                max = recordsMaxFiles + removedCount,
                disabled = saving,
                onPick = { uris -> addPhotos(uris) },
                onRemove = { id ->
                    if (id.startsWith("s:")) {
                        val saved = id.removePrefix("s:")
                        removedSaved = if (removedSaved.contains(saved)) removedSaved - saved else removedSaved + saved
                    } else {
                        newFiles = newFiles.filter { "n:${it.id}" != id }
                    }
                },
                // A new file dragged onto another new one takes its place.
                onMove = { from, to ->
                    val source = newFiles.indexOfFirst { "n:${it.id}" == from }
                    val target = newFiles.indexOfFirst { "n:${it.id}" == to }
                    if (source >= 0 && target >= 0) {
                        newFiles = newFiles.toMutableList().also { list -> list.add(target, list.removeAt(source)) }
                    }
                },
                face = { item ->
                    val saved = savedFiles.firstOrNull { "s:${it.id}" == item.id }
                    val fresh = newFiles.firstOrNull { "n:${it.id}" == item.id }
                    when {
                        saved != null -> if (saved.isImage) RecordsAuthImage(url = saved.url) else RecordsDocFace(saved.fileName)
                        fresh != null -> {
                            val preview = fresh.preview
                            if (preview != null) Image(preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else RecordsDocFace(fresh.name)
                        }
                    }
                },
                extra = {
                    if (recordsMaxFiles - usedSlots() > 0) {
                        PMButton(L("Choose files"), systemImage = "file-plus", variant = ButtonVariant.outline, size = ButtonSize.compact, enabled = !saving) {
                            importFiles.launch(arrayOf("application/pdf", "image/jpeg", "image/png", "image/heic", "image/gif", "image/webp"))
                        }
                    }
                },
            )
            Text(if (newFiles.size > 1) L("Drag to change the order.") else limits, style = Theme.text(12), color = Theme.inkSoft)
        }
    }

    @Composable
    fun DetailsStep() {
        FormFlow {
            PMTextField(L("Title"), text = titleBinding, key = "title", form = form, prompt = LF("e.g. %@", kind.titlePlaceholder), required = true, icon = "pen-line")

            val fields = kind.fields.filter { it.isShown(values) }
            if (fields.isNotEmpty()) {
                FormBlock(
                    question = FormQuestion.health,
                    title = LF("%@ details", if (RecordsText.isSpanish) kind.formLabel.lowercase() else kind.formLabel),
                    systemImage = kind.systemImage,
                ) {
                    FormGrid {
                        fields.forEach { field -> key(field.key) { FieldView(field) } }
                    }
                }
            }

            FormGrid {
                OptionalDateField(
                    label = kind.eventDateLabel, date = eventDate, placeholder = L("Choose a day"),
                    max = Instant.now(), key = "eventDate", form = form, optional = false, required = true, icon = "calendar-days",
                )
                AssigneeField()
            }

            PMTextField(
                if (kind == RecordsKind.vetVisit) L("Owner summary") else L("Summary"), text = summary, key = "summary", form = form,
                prompt = if (kind == RecordsKind.vetVisit) L("Short recap the owner can understand quickly") else L("Quick clinical summary"),
                multiline = true, icon = "align-left",
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionalDateField(
                    label = if (kind.hasNextDose) L("Next dose") else L("Follow-up date"), date = followUpDate,
                    placeholder = if (kind.hasNextDose) L("Add the next dose") else L("Add follow-up"),
                    min = LocalDate.now(zone).atStartOfDay(zone).toInstant(), key = "followUpDate", form = form, optional = false, icon = "calendar-clock",
                )
                if (kind.hasNextDose) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NextDosePick(L("In 3 weeks")) { it.plusWeeks(3) }
                        NextDosePick(L("In 1 month")) { it.plusMonths(1) }
                        NextDosePick(L("In 3 months")) { it.plusMonths(3) }
                        NextDosePick(L("In 1 year")) { it.plusYears(1) }
                    }
                    Text(L("A family on PawMiaw gets a reminder a week before."), style = Theme.text(13), color = Theme.inkSoft)
                }
            }

            PMTextField(
                L("Details"), text = details, key = "details", form = form,
                prompt = if (kind == RecordsKind.vetVisit) L("Owner-facing visit details, what happened today, and anything useful to remember.")
                else L("Clinical notes, observations, medication details, or anything the team should remember."),
                multiline = true, icon = "align-left",
            )

            FormBlock(
                question = FormQuestion.notes,
                title = L("Attachments"),
                hint = L("Images and PDFs that belong to this record, up to 10 MB each with a maximum of 6 files."),
                systemImage = "paperclip",
            ) {
                Attachments()
            }

            FormBlock(
                question = FormQuestion.notes,
                title = L("Internal"),
                hint = L("Staff-only context. This note stays separate from the owner-facing record."),
                systemImage = "lock",
            ) {
                PMTextField(
                    L("Internal note"), text = internalNote, key = "internalNote", form = form,
                    prompt = L("Private clinical context, follow-up rationale, or anything the team should keep internal."),
                    multiline = true, icon = "lock",
                )
            }
        }
    }

    ProviderModal(
        title = if (isEditing) L("Edit record") else L("Add record"),
        subtitle = if (isEditing) {
            if (correcting) L("Change what is needed. You sign the correction, and every signed version stays.")
            else L("Change what is needed. It stays a draft until it is signed.")
        } else L("Choose the pet, the kind of record, and write it down."),
        systemImage = "file-text",
        accent = ModalAccent.aqua,
        isDirty = isDirty,
        form = form,
        primaryTitle = primaryTitle,
        isWorking = saving,
        steps = if (stepOrder.size > 1) ModalSteps(stepOrder.map { stepLabel(it) }, icons = stepOrder.map { stepIcon(it) }, current = stepOrder.indexOf(step).coerceAtLeast(0)) else null,
        onBack = previousStep?.let { previous -> { step = previous } },
        primaryIcon = if (step == RecordsSheetStep.details) (if (correcting) "badge-check" else "file-text") else null,
        // The one line under "Guardar y firmar la corrección": whose signature, and who is told.
        primaryNote = if (correcting && step == RecordsSheetStep.details) {
            if (record?.onPawMiaw == true) L("Your signature goes on the new version, and the family sees what changed.")
            else L("Your signature goes on the new version.")
        } else null,
        onPrimary = { primary() },
        // iOS `.presentationDetents([.large])`: the modal's own whole height.
        modifier = modifier,
    ) {
        ContextPills(
            client = client?.ownerName ?: record?.clientName,
            linked = client?.let { it.householdId.nonEmpty != null } ?: record?.onPawMiaw,
            pets = listOfNotNull((chosenPet?.petName ?: record?.petName).nonEmpty),
        ) {
            if (step == RecordsSheetStep.details) recordsTypeChip(kind)
        }
        when (step) {
            RecordsSheetStep.selection -> SelectionStep()
            RecordsSheetStep.type -> TypeStep()
            RecordsSheetStep.details -> DetailsStep()
        }
    }
}

/** A choice's options, its placeholder first (nothing chosen). */
private fun menuOptions(field: RecordsField): List<Pair<String, String>> =
    listOf("" to L(field.placeholder)) + field.options.map { it.first to L(it.second) }

// MARK: - File pieces

/** A document's face: its icon and its kind ("PDF") on the pink wash. */
@Composable
private fun RecordsDocFace(name: String) {
    val dot = name.lastIndexOf('.')
    val ext = if (dot < 0) "" else name.substring(dot + 1).take(4).uppercase()
    Column(
        Modifier.fillMaxSize().background(Theme.wash(Theme.pink, 16.0)),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph("file-text", 24.dp, tint = Theme.inkStrong)
        Text(
            if (ext.isEmpty()) L("File") else ext,
            style = brandText(10, FontWeight.ExtraBold),
            color = Theme.inkStrong,
            modifier = Modifier.background(Theme.surface, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

// MARK: - Reading a picked file

private suspend fun readBytes(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
}

private suspend fun decodePreview(data: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    runCatching { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }.getOrNull()
}

private fun displayName(context: Context, uri: Uri): String {
    val fromProvider = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return fromProvider.nonEmpty ?: uri.lastPathSegment?.substringAfterLast('/').nonEmpty ?: "file"
}

/** The shared picker's client as the record sheet's, and back. */
private object RecordsClientBridge {
    fun picked(c: RecordsClient): PickedClient = PickedClient(
        id = c.id, ownerName = c.ownerName, ownerEmail = c.ownerEmail, ownerPhone = c.ownerPhone, householdId = c.householdId,
        photoUrl = c.photoUrl, status = c.status,
        pets = (c.pets ?: emptyList()).map { PickedPet(id = it.id, petName = it.petName, petSpecies = it.petSpecies, petBreed = it.petBreed, photoUrl = it.photoUrl, status = it.status, microchipNumber = it.microchipNumber) },
        petCount = c.petCount,
    )

    fun records(c: PickedClient): RecordsClient = RecordsClient(
        id = c.id, ownerName = c.ownerName, ownerEmail = c.ownerEmail, ownerPhone = c.ownerPhone, householdId = c.householdId,
        photoUrl = c.photoUrl, petCount = c.petCount,
        pets = (c.pets ?: emptyList()).map { RecordsClientPet(id = it.id, petName = it.petName, petSpecies = it.petSpecies, petBreed = it.petBreed, photoUrl = it.photoUrl, microchipNumber = it.microchipNumber, status = it.status) },
        status = c.status,
    )
}
