package com.pawmiaw.business.services

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Duration
import java.time.Instant

//
//  GroupsSeries.kt (iOS GroupsSeries.swift)
//
//  Around a group walk or class: the ones that repeat ("this one, or this and
//  every later one" when pets are added or it is cancelled), a session nobody
//  started on time, the route the phone of whoever leads it is recording, the
//  presses made with no signal, and handing a walk over halfway
//  (backend docs/flows/walks.md).
//

/** How many sessions a repeating one planned, and the dates it couldn't (closed, or its person or room taken). */
@Serializable
data class SvcSessionSeries(val id: String, val created: Int, val skipped: List<Skipped> = emptyList()) {
    @Serializable
    data class Skipped(val startsAt: String, val reason: String)

    companion object {
        /** "Tue 5 Jan, Tue 12 Jan and 3 more". */
        fun days(starts: List<String>): String {
            val shown = starts.take(4).joinToString(", ") { SvcTime.shortDay(it) }
            return if (starts.size > 4) shown + " " + LF("and %@ more", (starts.size - 4).toString()) else shown
        }
    }
}

@Serializable
data class SvcSessionAddResult(val later: Later? = null) {
    @Serializable
    data class Later(val added: Int, val full: List<String> = emptyList(), val failed: List<SvcSessionSeries.Skipped>? = null)
}

/** A home visit of this person still under way when they arrived somewhere else. */
@Serializable
data class SvcStillOpen(val appointmentId: String, val petName: String, val serviceLabel: String, val startedAt: String? = null)

/** Its day has come: before it nobody arrives and nothing starts. */
val SvcSessionDetail.dayHasCome: Boolean
    get() = DateText.parse(startsAt)?.let { DateText.dayKey(it) <= DateText.dayKey(Instant.now()) } ?: true

/** Minutes past its start with pets to take out and nobody started; null while it is on time. */
fun SvcSessionDetail.lateMinutes(now: Instant, after: Int): Int? {
    if (!active || started || staying.isEmpty()) return null
    val start = DateText.parse(startsAt) ?: return null
    val end = DateText.parse(endsAt) ?: return null
    // An earlier day's is a session that never happened, not a late one.
    return Duration.between(start, now).toMinutes().toInt().takeIf { it > after && now < end.plusSeconds(6 * 3600) }
}

// MARK: - Run without signal

/** This phone's queue for the workspace and the person signed in. */
fun svcOutbox(): SvcOutbox = SvcOutbox.store(Workspace.shared.current?.clinicId, SessionStore.shared.user?.id)

/** The presses a card already shows: none from a refused one on, for the ones behind it can't go through either. */
fun shownPresses(entries: List<SvcOutboxEntry>): List<SvcOutboxEntry> {
    val refused = mutableSetOf<String>()
    return entries.filter { entry ->
        if (entry.isPress && entry.state == "failed") refused.add(entry.itemId)
        entry.isPress && entry.itemId !in refused
    }
}

/** "/provider-appointments/<id>/check-in": whose it is. */
private val SvcOutboxEntry.petVisitId: String? get() = path.split('/').getOrNull(2)

/** The session with this phone's unsent presses on it. */
fun SvcSessionDetail.withPresses(entries: List<SvcOutboxEntry>): SvcSessionDetail {
    var rows = pets
    fun move(from: Set<String>, to: String, only: String? = null) {
        rows = rows.map { row -> if (row.status in from && (only == null || row.appointmentId == only)) row.copy(status = to) else row }
    }
    for (entry in shownPresses(entries).filter { it.itemId == SvcGroupWalkRecorder.key(id) }) {
        when (entry.kind) {
            "group_check_in" -> move(setOf("scheduled"), "checked_in", entry.petVisitId)
            "group_start" -> move(if (entry.body["everyone"].bool == true) setOf("scheduled", "checked_in") else setOf("checked_in"), "in_progress")
            "group_home" -> move(setOf("in_progress"), "completed", entry.petVisitId)
            "group_finish" -> move(setOf("in_progress"), "completed")
        }
    }
    return copy(pets = rows)
}

/** Whether the session is already where this press takes it (or further on): its answer was lost on the way. */
fun SvcSessionDetail.alreadyDone(entry: SvcOutboxEntry): Boolean {
    val status = pets.find { it.appointmentId == entry.petVisitId }?.status
    return when (entry.kind) {
        "group_check_in" -> status in setOf("checked_in", "in_progress", "completed")
        "group_home" -> status == "completed"
        "group_start" -> pets.any { it.status == "in_progress" || it.status == "completed" } && pets.none { it.status == "checked_in" }
        "group_finish" -> doneCount > 0 && withThem == 0
        else -> false
    }
}

/** Today's group sessions as they last loaded, to run them with no signal. */
object SvcSessionCache {
    private val kind = MapSerializer(String.serializer(), SvcSessionDetail.serializer())

    private fun key(clinicId: String, userId: String) = "sessions.v1.$clinicId.$userId"

    private fun isToday(session: SvcSessionDetail) = DateText.parse(session.startsAt)?.let { DateText.dayKey(it) == DateText.dayKey(Instant.now()) } == true

    private fun all(clinicId: String, userId: String): Map<String, SvcSessionDetail> =
        SvcDeviceStore.read(key(clinicId, userId))
            ?.let { data -> runCatching { API.json.decodeFromString(kind, data.decodeToString()) }.getOrNull() }
            ?.filterValues(::isToday) ?: emptyMap()

    fun save(session: SvcSessionDetail, clinicId: String?, userId: String?) {
        if (clinicId == null || userId == null || !isToday(session)) return
        // How to get into a home is never kept on the phone.
        val kept = all(clinicId, userId) + (session.id to session.copy(roster = session.roster?.map { it.copy(accessNotes = null) }))
        SvcDeviceStore.write(key(clinicId, userId), runCatching { API.json.encodeToString(kind, kept).toByteArray() }.getOrNull())
    }

    fun read(sessionId: String, clinicId: String?, userId: String?): SvcSessionDetail? =
        if (clinicId == null || userId == null) null else all(clinicId, userId)[sessionId]
}

/**
 * A group session as it is now: the server's, or today's copy on this phone with no signal — with the
 * presses still waiting here already on it. Its route goes on (or stops) with it.
 */
suspend fun svcReadSession(id: String): SvcSessionDetail {
    val box = svcOutbox()
    val clinicId = Workspace.shared.current?.clinicId
    val userId = SessionStore.shared.user?.id
    val loaded = try {
        API.get<SvcSessionDetail>("/provider-sessions/$id").also { if (box === svcOutbox()) SvcSessionCache.save(it, clinicId, userId) }
    } catch (error: APIError) {
        if (!error.isOffline) throw error
        SvcSessionCache.read(id, clinicId, userId) ?: throw error
    }
    val session = box.apply(loaded)
    if (box === svcOutbox()) SvcGroupWalkRecorder.read(session, box)
    return session
}

// MARK: - What the session says now

/** "Late · 20 min" in red, the route this phone records, and the presses still on it. */
@Composable
fun SvcSessionSignals(session: SvcSessionDetail) {
    // The page's clock, so it turns late while the page is open.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    val recorder = SvcGroupWalkRecorder
    val box = svcOutbox()
    session.lateMinutes(now, recorder.settings?.lateAfterMinutes ?: 15)?.let { minutes ->
        NoticeCard(
            tone = NoticeCard.Tone.problem,
            title = LF("Late · %d min", minutes),
            message = if (session.arrived > 0) L("Some are here already: start with them, and the late ones join.")
            else L("Nobody has started it. Start it, change its time, or tell the families."),
        )
    }
    if (recorder.isRecording(session.id)) {
        SvcRouteRecording(recorder.tracker)
    } else if (recorder.canTakeUp(session)) {
        Column(
            Modifier.fillMaxWidth().background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph("footprints", 16.dp, tint = Theme.inkSoft, modifier = Modifier.padding(top = 1.dp))
                Text(L("This phone isn’t recording the route."), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkSoft)
            }
            PMButton(L("Record the route on this phone"), systemImage = "radio", variant = ButtonVariant.outline) { recorder.takeUp(session, box) }
        }
    }
    val key = SvcGroupWalkRecorder.key(session.id)
    val failed = box.failed.filter { it.itemId == key }
    SvcOfflineBanner(online = SvcConnectivity.shared.online, waiting = box.waiting.count { it.itemId == key }, failed = failed.size, cachedAt = null)
    failed.forEach { entry ->
        SvcOutboxRow(entry, onRetry = { box.retry(entry.id) }, onDiscard = { box.discard(entry.id); announceDataChanged() })
    }
}

// MARK: - One that repeats

/** Only this session, or this and every later one of its series. */
@Composable
fun SvcSeriesScopeField(session: SvcSessionDetail, choice: MutableState<String>) {
    val later = session.laterInSeries ?: 0
    if (later <= 0) return
    FormBlock(question = FormQuestion.`when`, title = L("Which ones?"), systemImage = "repeat", required = true) {
        FormChoices(
            options = listOf(
                OptionCard("this", title = L("Only this one"), description = SvcTime.shortDay(session.startsAt), icon = "calendar"),
                OptionCard("following", title = L("This one and the later ones"), description = LP(later, "1 more after this", "%d more after this"), icon = "repeat"),
            ),
            selection = choice,
        )
    }
}

/** Cancelling a session, or it and the later ones of its series: each family is told once, with the reason. */
@Composable
fun SvcSessionCancelSheet(session: SvcSessionDetail, onDone: () -> Unit) {
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    val form = remember { FormState() }
    val which = remember { mutableStateOf("this") }
    val reason = remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val later = session.laterInSeries ?: 0

    fun submit() {
        val problems = listOf("reason" to (if (reason.value.nonEmpty == null) L("Write the reason.") else null))
        if (!form.check(problems)) return
        working = true
        scope.launch {
            try {
                val body = mutableMapOf<String, Any?>("reason" to reason.value.trim())
                if (which.value == "following") body["scope"] = "following"
                val result = SvcAPI.send<SvcSessionCancelResult>("POST", "/provider-sessions/${session.id}/cancel", body = body)
                val told = result.notifiedFamilies ?: 0
                val count = result.cancelledSessions ?: 1
                val done = if (count > 1) LF("%d sessions cancelled.", count) else L("Session cancelled.")
                Toast.show(if (told > 0) done + " " + LP(told, "1 family was told.", "%d families were told.") else done)
                result.keptSessions?.takeIf { it.isNotEmpty() }?.let { Toast.error(LF("Already under way, not cancelled: %@.", SvcSessionSeries.days(it))) }
                announceDataChanged()
                dismiss()
                onDone()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Toast.error(svcMessage(error))
            } finally {
                working = false
            }
        }
    }

    ProviderModal(
        title = LF("Cancel %@?", session.serviceLabel),
        subtitle = L("Every pet’s visit is cancelled and each family is told, with the reason."),
        systemImage = "triangle-alert",
        accent = ModalAccent.pink,
        isDirty = reason.value.isNotEmpty() || which.value != "this",
        form = form,
        primaryTitle = if (which.value == "following") LF("Cancel the %d sessions", later + 1) else L("Cancel the session"),
        primaryVariant = ButtonVariant.destructive,
        isWorking = working,
        cancelTitle = L("Keep it"),
        primaryIcon = "calendar-x-2",
        onPrimary = { submit() },
    ) {
        FormFlow {
            SvcSeriesScopeField(session, which)
            PMTextField(L("Why is it cancelled?"), text = reason, key = "reason", form = form, multiline = true, required = true, icon = "notebook-pen")
        }
    }
}

// MARK: - Handed over

/** A walk already out goes to someone else: they hear it, and from then on their phone draws the route. */
@Composable
fun SvcSessionHandoverSheet(session: SvcSessionDetail, people: List<SvcMember>, onDone: () -> Unit) {
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    val chosen = remember { mutableStateOf<String?>(null) }
    var clash by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val candidates = people.filter { it.id != session.assignedMember?.id }
    LaunchedEffect(chosen.value) { clash = null }

    fun submit() {
        val member = candidates.find { it.id == chosen.value } ?: return Toast.error(L("Choose a person"))
        working = true
        scope.launch {
            try {
                val body = mutableMapOf<String, Any?>("assignedOrganizationMemberId" to member.id)
                if (clash != null) body["allowDoubleBooking"] = true
                SvcAPI.send<SvcIgnored>("PATCH", "/provider-sessions/${session.id}", body = body)
                Toast.show(LF("%@ takes it from here.", member.shownName))
                announceDataChanged()
                dismiss()
                onDone()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (svcCode(error) == "visit_conflict") clash = svcMessage(error) else Toast.error(svcMessage(error))
            } finally {
                working = false
            }
        }
    }

    ProviderModal(
        title = L("Someone else takes over"),
        subtitle = L("The pets still out go on with them. The ones already home stay as they are."),
        systemImage = "user-round-cog",
        accent = ModalAccent.lavender,
        isDirty = chosen.value != null,
        primaryTitle = if (clash != null) L("Hand it over anyway") else L("Hand it over"),
        isWorking = working,
        primaryIcon = "user-round-cog",
        primaryDisabled = candidates.isEmpty(),
        onPrimary = { submit() },
    ) {
        if (candidates.isEmpty()) {
            FormNotice(message = L("Nobody else can take this visit."))
        } else {
            FormChoices(options = candidates.map { OptionCard(it.id, title = it.shownName, icon = "user-round", hue = Hue.teal) }, selection = chosen)
            clash?.let { FormNotice(tone = FormNotice.Tone.warn, title = L("Double booking"), message = it) }
        }
    }
}
