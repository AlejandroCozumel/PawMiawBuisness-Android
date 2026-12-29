package com.pawmiaw.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

//
//  "Continue on Free" (paw-miaw-backend routes/provider-billing.ts `previewFreePlanRoute`,
//  `chooseFreePlanRoute`; lib/provider-free-plan.ts): once a plan or a trial ended, the owner
//  may go on alone on the Free plan. The sheet says first what that means — everyone else
//  pauses (and comes back on a bigger plan), invitations still waiting are withdrawn, and one
//  location stays open (the main one unless chosen) — then moves the business and reads it
//  again, as "Check again" does. Nothing is deleted.
//

/** `GET /provider-subscriptions/free/preview`. */
@Serializable
data class FreePlanPreview(
    /** Already within Free: nobody pauses, one location. */
    val fits: Boolean? = null,
    /** The people who would pause (everyone active but the owner). */
    val members: List<Member> = emptyList(),
    val pendingInvitations: Int = 0,
    /** The active locations, the main one first. */
    val locations: List<Location> = emptyList(),
    val storage: Storage? = null,
    val limits: Limits? = null,
) {
    @Serializable
    data class Member(val memberId: String, val userId: String? = null, val name: String? = null, val role: String? = null)

    @Serializable
    data class Location(val id: String, val name: String, val isPrimary: Boolean = false)

    @Serializable
    data class Storage(val usedBytes: Long? = null, val limitBytes: Long? = null)

    @Serializable
    data class Limits(val users: Int? = null, val locations: Int? = null, val storageBytes: Long? = null, val olfatoMonthlyQuestions: Int? = null)
}

/** `POST /provider-subscriptions/free`: who and what waits for a bigger plan. */
@Serializable
private data class FreePlanAnswer(val pausedMembers: Int? = null, val pausedLocations: Int? = null)

/** The Free plan's storage when the server doesn't say: 1 GB. */
private const val freeStorageFallback: Long = 1L shl 30

@Composable
fun ContinueOnFreeSheet(modifier: Modifier = Modifier, doneTitle: String = L("Done"), onMoved: () -> Unit = {}) {
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<FreePlanPreview?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val keep = remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<PlanDone?>(null) }

    suspend fun load() {
        try {
            val answer: FreePlanPreview = API.get("/provider-subscriptions/free/preview")
            preview = answer
            loadError = null
            // The main location stays unless another is chosen.
            if (keep.value == null) keep.value = (answer.locations.firstOrNull { it.isPrimary } ?: answer.locations.firstOrNull())?.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = errorText(e)
        }
    }

    LaunchedEffect(Unit) { load() }

    fun submit() {
        if (working) return
        val shown = preview ?: return
        working = true
        refusal = null
        scope.launch {
            try {
                val body = mutableMapOf<String, Any?>()
                // Only a choice to make with more than one location; left out, the server keeps the main one.
                if (shown.locations.size > 1) keep.value?.let { body["keepLocationId"] = it }
                val moved: FreePlanAnswer = API.post("/provider-subscriptions/free", body)
                done = PlanDone.Free(moved.pausedMembers ?: 0, moved.pausedLocations ?: 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A paid plan still running, a Free business already had, billing under review: the server's words.
                refusal = errorText(e)
            } finally {
                working = false
            }
        }
    }

    // The business is on Free: read it again however the last page is left. The paused screen (and this
    // sheet with it) goes, so it runs in Workspace's own scope.
    fun readAgain() {
        done = null
        Workspace.shared.launch {
            Workspace.shared.load(showLoading = false)?.let { Toast.error(it) }
            announceDataChanged()
        }
    }
    DisposableEffect(Unit) { onDispose { if (done != null) readAgain() } }
    done?.let {
        PlanDonePage(it, modifier, doneTitle = doneTitle) {
            readAgain()
            onMoved()
            dismiss()
        }
        return
    }

    val storage = PlanLimit.bytes(preview?.limits?.storageBytes ?: freeStorageFallback, appLocale)
    ProviderModal(
        title = L("Continue on the Free plan"),
        subtitle = LF("On Free you work on your own at one location, with %@ for files. Nothing is deleted.", storage),
        systemImage = "sparkles",
        accent = ModalAccent.blue,
        primaryTitle = L("Continue on Free"),
        primaryIcon = "check",
        primaryDisabled = preview == null,
        isWorking = working,
        onPrimary = { submit() },
        modifier = modifier,
    ) {
        val shown = preview
        val failed = loadError
        when {
            shown == null && failed != null -> ErrorState(message = failed, retry = { load() })
            shown == null -> LoadingState()
            else -> {
                refusal?.let { FormNotice(tone = FormNotice.Tone.danger, message = it) }
                if (shown.members.isNotEmpty()) {
                    ModalSection(
                        title = L("These people pause"),
                        subtitle = L("They keep their history and come back when you upgrade."),
                        systemImage = "users-round",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            shown.members.forEach { member -> FreePlanPersonRow(member) }
                        }
                    }
                }
                if (shown.locations.size > 1) {
                    ModalSection(
                        title = L("Location that stays open"),
                        subtitle = L("The others pause, with their visits waiting to be moved."),
                        systemImage = "map-pin",
                    ) {
                        FormChoices(
                            options = shown.locations.map { location ->
                                OptionCard(
                                    value = location.id,
                                    title = location.name,
                                    icon = "map-pin",
                                    badge = if (location.isPrimary) L("Main") else null,
                                )
                            },
                            selection = keep,
                            stacked = true,
                        )
                    }
                }
                if (shown.pendingInvitations > 0) {
                    FormNotice(
                        tone = FormNotice.Tone.warn,
                        icon = "mail",
                        message = LP(shown.pendingInvitations, "1 pending invitation is withdrawn.", "%d pending invitations are withdrawn."),
                    )
                }
            }
        }
    }
}

/** One person who pauses: their name and role. */
@Composable
private fun FreePlanPersonRow(member: FreePlanPreview.Member) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph("pause", 16.dp, tint = Theme.inkSoft)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(member.name.nonEmpty ?: L("Someone on the team"), style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
            member.role.nonEmpty?.let { Text(WorkspaceRole.label(it), style = Theme.text(13), color = Theme.inkSoft) }
        }
    }
}
