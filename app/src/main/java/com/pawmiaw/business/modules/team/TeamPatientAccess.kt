package com.pawmiaw.business.team

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

//
//  TeamPatientAccess.kt (iOS TeamPatientAccess.swift)
//
//  Settings › Patient history (docs/patient-access.md in PawMiawIos): whether vets and support
//  staff read every patient's history or only the ones in their care, and how long care keeps
//  one open. Owners and admins only. A business from before the choice has nothing chosen:
//  everyone keeps what they had, and Home asks. Each person's own setting is in their access.
//

/** `GET/PUT /provider-patients/access-settings`. */
@Serializable
data class TeamPatientAccess(
    /** "all", "assigned", or null while nobody has chosen. */
    val patientAccess: String? = null,
    val careDays: Int? = null,
    val careDaysChoices: List<Int>? = null,
    /** Not chosen yet, and there is someone on the team it is about. */
    val needsChoice: Boolean? = null,
    /** After saving: people limited by hand who stay with only their patients. */
    val keptLimited: Int? = null,
) {
    val days: Int get() = careDays ?: defaultDays

    /** The days to choose from, with the one saved even if it isn't offered any more. */
    fun dayChoices(chosen: Int): List<Int> = ((careDaysChoices ?: listOf(0, 3, 7, 14, 30)) + chosen).distinct().sorted()

    /** Only what changed is sent; empty when nothing did. */
    fun changes(choice: String?, days: Int): Map<String, Any?> = buildMap {
        if (choice != null && choice != patientAccess) put("patientAccess", choice)
        if (days != this@TeamPatientAccess.days) put("careDays", days)
    }

    companion object {
        const val path = "/provider-patients/access-settings"
        const val defaultDays = 7

        /** The Home card: only an owner or admin, and only when the server says the choice is waiting. */
        fun asks(settings: TeamPatientAccess?, isOwnerOrAdmin: Boolean): Boolean = isOwnerOrAdmin && settings?.needsChoice == true

        fun daysLabel(days: Int): String = if (days == 0) L("Until it ends") else LP(days, "1 day", "%d days")
    }
}

/** One person's own setting, as the access sheet chooses it. */
enum class TeamPatientChoice(val rawValue: String) {
    same("same"), all("all"), assigned("assigned");

    /** What the server keeps: null = what the business chose. */
    val value: String? get() = if (this == same) null else rawValue

    /** The care role's own rule is its pets, whatever the business chose. */
    fun label(role: String): String = when (this) {
        same -> if (role == PatientAccessRules.careRole) L("As the role says: only the pets in their care") else L("Same as the business")
        all -> L("All@patients")
        assigned -> L("Only assigned")
    }

    companion object {
        /** A value this version doesn't know reads as the business's. */
        fun of(saved: String?): TeamPatientChoice = if (saved == null) same else entries.firstOrNull { it.rawValue == saved } ?: same

        /** It is about people who read records; owners and admins always see every patient. `roles`: the server has the rule. */
        fun asked(isOwnerOrAdmin: Boolean, roles: List<TeamRolePermissions>?, role: String, permissions: Collection<String>): Boolean =
            isOwnerOrAdmin && TeamRole.hasCareRole(roles) && role != "owner" && role != "admin" && Permission.recordsView.rawValue in permissions

        /**
         * Whose history someone sees, as "all" or "assigned"; null when it isn't known, or isn't
         * about them. Their own setting, else their role's, else what the business chose.
         */
        fun sees(own: String?, role: String, permissions: Collection<String>, business: TeamPatientAccess?): String? {
            if (role == "owner" || role == "admin") return null
            if (Permission.recordsView.rawValue !in permissions || Permission.clientsView.rawValue !in permissions) return null
            of(own).value?.let { return it }
            // The business's choice speaks for these; anyone else who reads records is held to their patients.
            if (role != "vet" && role != "support_staff" && role != "receptionist") return assigned.value
            return of(business?.patientAccess).value
        }
    }
}

@Composable
fun TeamPatientAccessSection(modifier: Modifier = Modifier) {
    val flash = remember { TeamSavedFlash() }
    var settings by remember { mutableStateOf<TeamPatientAccess?>(null) }
    var failed by remember { mutableStateOf(false) }
    /** The server doesn't have it yet. */
    var missing by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableIntStateOf(TeamPatientAccess.defaultDays) }
    var saving by remember { mutableStateOf(false) }
    var kept by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun reset(saved: TeamPatientAccess) {
        choice = saved.patientAccess
        days = saved.days
    }

    suspend fun load() {
        failed = false
        try {
            val loaded: TeamPatientAccess = API.get(TeamPatientAccess.path)
            settings = loaded
            reset(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if ((e as? APIError)?.status == 404) missing = true else failed = true
        }
    }

    fun save(current: TeamPatientAccess) {
        val body = current.changes(choice, days)
        if (body.isEmpty() || saving) return
        saving = true
        scope.launch {
            try {
                val saved: TeamPatientAccess = API.put(TeamPatientAccess.path, body)
                settings = saved
                reset(saved)
                kept = saved.keptLimited ?: 0
                flash.mark()
                announceDataChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // What was chosen goes back to what is saved: nothing on screen that isn't.
                reset(current)
                Toast.error(errorText(e, fallback = L("Could not save. Try again.")))
            } finally {
                saving = false
            }
        }
    }

    val tint = Hue.mint.color
    val current = settings
    if (current != null) {
        TeamSaveSection(
            title = L("Patient history"),
            subtitle = L("Whose history your vets and support staff see."),
            systemImage = "file-heart",
            tint = tint,
            look = TeamCardLook.settings,
            state = flash.state(saving = saving, dirty = current.changes(choice, days).isNotEmpty()),
            onSave = { save(current) },
            onDiscard = { reset(current) },
            modifier = modifier,
        ) {
            Disabled(saving) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OptionCards(
                        options = listOf(
                            OptionCard(
                                "all", title = L("All patients"),
                                description = L("Vets and support staff see any patient’s history in the business, at every location. Recommended."),
                                icon = "users-round", accent = tint,
                            ),
                            OptionCard(
                                "assigned", title = L("Only assigned patients"),
                                description = L("They see their clients’ pets and the ones in their care: visits, stays, hospital, and follow-ups from their visits."),
                                icon = "user-round", accent = Theme.aqua,
                            ),
                        ),
                        selection = stateOf<String?>({ choice }, { flash.clear(); kept = 0; choice = it }),
                    )
                    MenuField(
                        label = L("How long they keep seeing the history after care ends"),
                        options = current.dayChoices(days).map { it to TeamPatientAccess.daysLabel(it) },
                        selection = stateOf({ days }, { flash.clear(); days = it }),
                    )
                }
            }
            if (kept > 0) {
                NoticeCard(
                    tone = NoticeCard.Tone.warning,
                    message = LP(
                        kept, "1 person you had already limited still sees only their patients. Change it in Team.",
                        "%d people you had already limited still see only their patients. Change it in Team.",
                    ),
                    icon = "eye-off",
                )
            }
            Text(
                L("Seeing isn’t changing: editing, signing, prescribing and charging depend on each person’s permissions. Whoever hands over or charges medicines still sees everyone’s prescriptions. Each time someone opens a history, it is recorded."),
                style = Theme.text(14),
                color = Theme.inkSoft,
            )
        }
    } else if (!missing) {
        TeamPanel(title = L("Patient history"), systemImage = "file-heart", tint = tint, look = TeamCardLook.settings, modifier = modifier) {
            if (failed) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(L("Could not load this setting."), style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong, textAlign = TextAlign.Center)
                    PMButton(L("Try again"), variant = ButtonVariant.outline) { scope.launch { load() } }
                }
            } else {
                TeamProgress(minHeight = 120.dp)
            }
        }
    }
    LaunchedEffect(Unit) { load() }
}
