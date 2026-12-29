package com.pawmiaw.business

import android.icu.text.ListFormatter
import com.pawmiaw.business.clients.ClientsAddPetSheet
import com.pawmiaw.business.clients.ClientsClient
import com.pawmiaw.business.clients.ClientsClientActivity
import com.pawmiaw.business.clients.ClientsCreateSheet
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

//
//  Who something is for (iOS ClientPetPicker.swift, web client-pet-picker.tsx). The pets are the
//  buttons: one tap on a pet chooses it and its client; several of a client's pets go together.
//  One flat list on the whole drawer, the search always on top; what was chosen is said at the
//  bottom, over the drawer's button. The one picker of every drawer that starts with a family:
//  booking, a stay, a home stay, admitting, a prescription, a bill, the Store.
//
//  Search, the same everywhere: the server searches (`GET /provider-clients`), 250 ms after
//  typing stops, from 2 characters; under that the most recent clients show. Results come 20
//  at a time and load on as the list scrolls; the count is the server's.
//

@Serializable
data class PickedPet(
    val id: String,
    val petName: String? = null,
    val petSpecies: String? = null,
    val petBreed: String? = null,
    val photoUrl: String? = null,
    val status: String? = null,
    val microchipNumber: String? = null,
    val weight: Double? = null,
) {
    val name: String get() = petName ?: ""
}

@Serializable
data class PickedClient(
    val id: String,
    val ownerName: String? = null,
    val ownerEmail: String? = null,
    val ownerPhone: String? = null,
    val householdId: String? = null,
    val photoUrl: String? = null,
    val status: String? = null,
    val pets: List<PickedPet>? = null,
    val petCount: Int? = null,
    /** The last and the next visit, and what they owe; only from the server's list. */
    val activity: ClientsClientActivity? = null,
) {
    val name: String get() = ownerName ?: ""
    val activePets: List<PickedPet> get() = (pets ?: emptyList()).filter { it.status != "archived" }
}

/** A client just added, as the picker keeps one (iOS `PickedClient.init(_:)`). */
fun PickedClient(client: ClientsClient): PickedClient = PickedClient(
    id = client.id, ownerName = client.ownerName, ownerEmail = client.ownerEmail, ownerPhone = client.ownerPhone,
    householdId = client.householdId, photoUrl = client.photoUrl, status = client.status,
    pets = client.allPets.map {
        PickedPet(it.id, it.petName, it.petSpecies, it.petBreed, it.photoUrl, it.status, it.microchipNumber, it.weight)
    },
    petCount = client.petCount, activity = client.activity,
)

object ClientSearch {
    /** Searches start at two characters (one matches almost everyone). */
    const val minimumCharacters = 2
    const val pageSize = 20
    val debounce: Duration = 250.milliseconds

    /** The text worth sending, or null (show the most recent clients). */
    fun query(text: String): String? {
        val trimmed = text.trim()
        return if (trimmed.codePointCount(0, trimmed.length) >= minimumCharacters) trimmed else null
    }
}

/**
 * What a sheet says about one client in the picker's list (web `ClientRowState`): left out (the
 * client a pet is already with), shown but not choosable, and a line under the contact.
 */
data class ClientRowState(
    val hidden: Boolean = false,
    val disabled: Boolean = false,
    val note: String? = null,
) {
    companion object {
        val hidden = ClientRowState(hidden = true)
    }
}

/** `ClientPetPicker.Pets`. */
object ClientPetPicker {
    enum class Pets { none, one, several }
}

/** `inline`: how many clients show at first. */
private const val INLINE_ROWS = 5
/** Pets shown per client before "+12". */
private const val PETS_SHOWN = 8

/**
 * The client (and pet) picker.
 * - `assignedMemberId`: only this member's clients (a vet who sees only their own).
 * - `petNote`: a line under a pet (why a room won't take it) and whether it can't be chosen, as (text, disabled).
 * - `petHint`: said with the choice: with several pets, how they go together; with one that may be
 *   left out, when to.
 * - `rowState`: each client's row: hidden, disabled, a note (web `rowState`). Hidden ones leave the count too.
 * - `canAdd`: offer someone new (web `canAdd`): off where the client must already exist.
 * - `emptyText`: what the list says when nobody is there and nothing was searched.
 * - `unlinked`: only clients whose family isn't on PawMiaw (web `unlinked`).
 * - `inline`: among other questions: a few clients at a time, folded to the chosen one.
 */
@Composable
fun ClientPetPicker(
    client: MutableState<PickedClient?>,
    petIds: MutableState<List<String>>,
    pets: ClientPetPicker.Pets = ClientPetPicker.Pets.one,
    petRequired: Boolean = false,
    key: String = "client",
    petKey: String = "pet",
    form: FormState? = null,
    assignedMemberId: String? = null,
    petNote: ((PickedPet) -> Pair<String, Boolean>?)? = null,
    petHint: String? = null,
    rowState: ((PickedClient) -> ClientRowState?)? = null,
    canAdd: Boolean = true,
    emptyText: String? = null,
    unlinked: Boolean = false,
    inline: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val search = remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<PickedClient>>(emptyList()) }
    var total by remember { mutableStateOf<Int?>(null) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf<String?>(null) }
    // `inline`: the list is open; once someone is chosen it folds to them. A client handed in starts folded.
    var listOpen by remember { mutableStateOf(client.value == null) }
    var limit by remember { mutableIntStateOf(INLINE_ROWS) }
    // The new-client form over this drawer, started with what was typed.
    var adding by remember { mutableStateOf<String?>(null) }
    // The new-pet form of a client who has none.
    var addingPet by remember { mutableStateOf<ClientsClient?>(null) }
    var openingPet by remember { mutableStateOf<String?>(null) }
    // Clients whose every pet is shown.
    var unfolded by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()
    val stage = LocalModalStage.current

    val query = ClientSearch.query(search.value)
    val chosenClient = client.value
    val problem = form?.error(key) ?: if (petKey == key) null else form?.error(petKey)

    // The same people as "Add client" on Clients: the server asks for all three.
    val workspace = Workspace.shared
    val mayAdd = canAdd && workspace.can(Permission.clientsCreate) && workspace.can(Permission.petsCreate) &&
        (workspace.can(Permission.clientsAssignSelf) || workspace.can(Permission.clientsAssignAnyone))

    suspend fun load(reset: Boolean) {
        val text = ClientSearch.query(search.value)
        if (reset) asked = text ?: ""
        loading = true
        try {
            val offset = if (reset) 0 else found.size
            val page: Page<PickedClient>? = try {
                API.get(
                    "/provider-clients",
                    mapOf(
                        "limit" to ClientSearch.pageSize.toString(),
                        "offset" to offset.toString(),
                        "search" to text,
                        "assignedOrganizationMemberId" to assignedMemberId,
                        "unlinked" to (if (unlinked) "true" else null),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            // A slower answer for an older search never replaces a newer one.
            if (text != ClientSearch.query(search.value)) return
            val items = page?.items ?: emptyList()
            found = if (reset) items else found + items.filter { item -> found.none { it.id == item.id } }
            total = page?.total
            hasMore = page?.hasMore ?: (items.size == ClientSearch.pageSize)
        } finally {
            loading = false
        }
    }

    /** A tap on the client: them, with their only pet; a second tap un-chooses. */
    fun choose(entry: PickedClient) {
        form?.clear(key)
        if (entry.id == client.value?.id) {
            if (!inline) {
                client.value = null
                petIds.value = emptyList()
            }
            listOpen = false
            return
        }
        client.value = entry
        val available = entry.activePets.filter { petNote?.invoke(it)?.second != true }
        petIds.value = if (pets != ClientPetPicker.Pets.none && available.size == 1) listOf(available[0].id) else emptyList()
        listOpen = false
    }

    /** A tap on a pet: the pet and its client at once. */
    fun tap(pet: PickedPet, entry: PickedClient) {
        form?.clear(key)
        form?.clear(petKey)
        if (entry.id != client.value?.id) {
            client.value = entry
            petIds.value = listOf(pet.id)
        } else if (pet.id in petIds.value) {
            petIds.value = petIds.value.filter { it != pet.id }
        } else {
            petIds.value = if (pets == ClientPetPicker.Pets.several) petIds.value + pet.id else listOf(pet.id)
        }
        listOpen = false
    }

    /** Someone already on file, found while adding: they are the one. */
    fun choose(id: String) {
        scope.launch {
            try {
                choose(API.get<PickedClient>("/provider-clients/$id"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.error(e)
            }
        }
    }

    fun openPetForm(id: String) {
        openingPet = id
        scope.launch {
            try {
                addingPet = API.get<ClientsClient>("/provider-clients/$id")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.error(e)
            } finally {
                openingPet = null
            }
        }
    }

    LaunchedEffect(chosenClient?.id) { if (chosenClient?.id == null) listOpen = true }
    LaunchedEffect(query ?: "", assignedMemberId ?: "", unlinked) {
        if (asked != null) delay(ClientSearch.debounce)
        load(reset = true)
    }

    // The chosen client first when the search didn't find them, then what it found; hidden rows left out.
    val visible = found.filter { rowState?.invoke(it)?.hidden != true }
    val shown = chosenClient?.takeIf { c -> found.none { it.id == c.id } }?.let { listOf(it) + visible } ?: visible
    // The server's count, less the rows a drawer hides (web: `total - hiddenCount`).
    val resultCount = ((total ?: found.size) - (found.size - visible.size)).coerceAtLeast(0)

    // Drawn by the drawer, over the list: what it says is read as state, so it follows the search.
    val headProblem by rememberUpdatedState(problem)
    val headCount by rememberUpdatedState(resultCount)
    val headAdds by rememberUpdatedState(mayAdd)
    val top: @Composable () -> Unit = {
        val problem = headProblem
        val searching = ClientSearch.query(search.value) != null
        Column(Modifier.fillMaxWidth()) {
            SearchField(prompt = L("Pet, client or phone"), text = search, height = 52.dp, shape = SearchField.Shape.drawer, invalid = problem != null)
            if (problem != null) Box(Modifier.padding(top = 8.dp)) { FieldError(problem) }
            // "Recent" with the way to add someone; what was searched, with how many there are.
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (!searching) L("Recent@clients") else LP(headCount, "%d client", "%d clients"), Modifier.weight(1f), style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkSoft)
                if (headAdds && !searching) PMButton(L("New client"), systemImage = "plus", variant = ButtonVariant.link, size = ButtonSize.modal) { adding = "" }
            }
        }
    }

    // What the bottom of the drawer says, and the search that stays on top of it.
    if (stage != null && !inline) {
        val choice = pickerChoice(chosenClient, petIds.value, pets, petRequired, petHint)
        val head by rememberUpdatedState(top)
        SideEffect { stage.choice = choice }
        DisposableEffect(stage) {
            val pinned: @Composable () -> Unit = { head() }
            stage.pinned = pinned
            onDispose {
                stage.choice = null
                if (stage.pinned === pinned) stage.pinned = null
            }
        }
        // The next 20 as the end of the list comes near.
        LaunchedEffect(stage) {
            snapshotFlow { hasMore && !loading && stage.scroll.maxValue - stage.scroll.value < 900 }.collect { if (it) load(reset = false) }
        }
    }

    @Composable
    fun Pets(entry: PickedClient) = PetButtons(
        entry = entry, petIds = petIds.value, query = query, petNote = petNote,
        open = entry.id in unfolded, onUnfold = { unfolded = unfolded + entry.id },
        canAddPet = canAdd && workspace.can(Permission.petsCreate), opening = openingPet == entry.id, busy = openingPet != null,
        onAddPet = { openPetForm(entry.id) }, onTap = { tap(it, entry) },
    )

    @Composable
    fun Rows(entries: List<PickedClient>) {
        if (entries.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = if (inline) 0.dp else ModalSide, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val waiting = loading || asked == null
                if (waiting) CircularProgressIndicator(Modifier.size(18.dp), color = Theme.blue, strokeWidth = 2.dp)
                Text(
                    when {
                        waiting -> L("Searching clients…")
                        query != null -> LF("Nobody matches “%@”.", query)
                        emptyText != null -> emptyText
                        workspace.can(Permission.clientsAssignAnyone) -> L("No clients exist yet. Add a client and their pet first.")
                        else -> L("You have no clients of your own yet.")
                    },
                    style = Theme.text(15), color = Theme.inkSoft,
                )
            }
        }
        entries.forEachIndexed { index, entry ->
            androidx.compose.runtime.key(entry.id) {
                val state = rowState?.invoke(entry)
                val chosen = entry.id == chosenClient?.id
                val off = state?.disabled == true && !chosen
                val side = if (inline) 0.dp else ModalSide
                Disabled(off) {
                    Column(Modifier.fillMaxWidth().alpha(if (off) 0.55f else 1f)) {
                        if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = side).height(1.dp).background(if (chosen) Color.Transparent else Theme.borderSoft))
                        BoxWithConstraints(
                            Modifier
                                .fillMaxWidth()
                                .background(if (chosen) Theme.blueWash else Color.Transparent, if (inline) RoundedCornerShape(Theme.boxRadius) else RectangleShape)
                                .padding(horizontal = if (inline) 12.dp else side, vertical = 14.dp),
                        ) {
                            val who: @Composable () -> Unit = {
                                ClientLine(entry, chosen = chosen, query = query, namesPets = pets == ClientPetPicker.Pets.none, note = state?.note) { choose(entry) }
                            }
                            if (pets != ClientPetPicker.Pets.none && maxWidth >= 520.dp) {
                                // Room for the pets beside their person (an open phone, a tablet).
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) { who() }
                                    Box(Modifier.weight(1f)) { Pets(entry) }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    who()
                                    if (pets != ClientPetPicker.Pets.none) Pets(entry)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Someone new (a walk-in): added here with what was typed, without leaving what is being made.
    @Composable
    fun AddTyped() {
        if (!mayAdd || query == null || loading) return
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .dashedBorder(Theme.borderWidth, Theme.borderStrong, 26.dp, 5.dp, 4.dp)
                .plainButton { adding = query }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph("plus", 18.dp, tint = Theme.blue)
            Text(LF("Add “%@” as a new client", query), style = Theme.text(15, FontWeight.Bold), color = Theme.blue, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    if (inline) {
        Column(modifier.fillMaxWidth().formScrollTarget(key, form)) {
            if (chosenClient != null && !listOpen) {
                // The chosen client and their pets, with the way back to the list.
                Column(
                    Modifier.fillMaxWidth().background(Theme.blueWash, RoundedCornerShape(Theme.boxRadius)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(chosenClient.name, style = Theme.text(17, FontWeight.Bold), color = Theme.inkStrong)
                            pickerContact(chosenClient, null)?.let { Text(it, style = Theme.text(14), color = Theme.inkSoft) }
                        }
                        PMButton(L("Change"), variant = ButtonVariant.link, size = ButtonSize.small) { listOpen = true }
                    }
                    if (pets != ClientPetPicker.Pets.none) Pets(chosenClient)
                    if (problem != null) FieldError(problem)
                }
            } else {
                top()
                Rows(shown.take(limit))
                if (shown.size > limit || hasMore) {
                    PMButton(L("Show more"), systemImage = "chevron-down", variant = ButtonVariant.ghost, size = ButtonSize.compact, fullWidth = true, isWorking = loading, tint = Theme.blue) {
                        limit += INLINE_ROWS
                        if (limit > shown.size && hasMore) scope.launch { load(reset = false) }
                    }
                }
                Box(Modifier.padding(top = 8.dp)) { AddTyped() }
            }
        }
    } else {
        Column(modifier.fillMaxWidth().formScrollTarget(key, form)) {
            if (petKey != key) Box(Modifier.formScrollTarget(petKey, form))
            if (stage == null) top()
            Column(Modifier.bleedsToModalEdges()) {
                Rows(shown)
                if (loading && shown.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Theme.blue, strokeWidth = 2.dp)
                    }
                }
            }
            Box(Modifier.padding(top = 8.dp)) { AddTyped() }
        }
    }

    adding?.let { typed ->
        AppSheet(onDismissRequest = { adding = null }) {
            ClientsCreateSheet(typed = typed, choosing = true, onOpenClient = { choose(it) }) { choose(PickedClient(it)) }
        }
    }
    addingPet?.let { owner ->
        AppSheet(onDismissRequest = { addingPet = null }) {
            ClientsAddPetSheet(client = owner) { saved ->
                val entry = PickedClient(saved)
                found = found.map { if (it.id == entry.id) entry else it }
                choose(entry)
            }
        }
    }
}

/** What the bottom of the drawer says. */
private fun pickerChoice(client: PickedClient?, petIds: List<String>, pets: ClientPetPicker.Pets, petRequired: Boolean, petHint: String?): ModalChoice {
    val none = pets == ClientPetPicker.Pets.none
    val chosen = client?.activePets?.filter { it.id in petIds } ?: emptyList()
    if (client == null || !(none || !petRequired || chosen.isNotEmpty())) {
        return ModalChoice(
            hint = when (pets) {
                ClientPetPicker.Pets.none -> L("Tap a client to continue")
                ClientPetPicker.Pets.one -> if (petRequired) L("Tap a pet to continue") else L("Tap a client, or one of their pets")
                ClientPetPicker.Pets.several -> L("Tap one or more pets to continue")
            },
        )
    }
    if (chosen.isEmpty()) return ModalChoice(title = client.name, detail = if (none) null else petHint)
    val together = if (chosen.size > 1) petHint else null
    return ModalChoice(
        title = ListFormatter.getInstance(appLocale).format(chosen.map { it.name }),
        detail = listOfNotNull(client.name.nonEmpty, together.nonEmpty).joinToString(" · "),
        pets = chosen,
    )
}

/** The phone (the email when that is what was searched, or all there is), then the visit that says who they are. */
private fun pickerContact(entry: PickedClient, query: String?): String? {
    val email = entry.ownerEmail.nonEmpty
    val phone = entry.ownerPhone.nonEmpty?.let(PhoneText::display)
    val searchedEmail = email != null && query != null && matchParts(email, query).any { it.second }
    val main = (if (searchedEmail) email else phone ?: email) ?: return null
    val next = DateText.parse(entry.activity?.nextVisitAt)
    val last = DateText.parse(entry.activity?.lastVisitAt)
    val visit = if (next != null) LF("Next visit %@", DateText.dayInText(next)) else if (last != null) LF("Last visit %@", DateText.dayInText(last)) else null
    return listOfNotNull(main, visit).joinToString(" · ")
}

/** Who they are, and in red what they owe. */
@Composable
private fun ClientLine(entry: PickedClient, chosen: Boolean, query: String?, namesPets: Boolean, note: String?, action: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().plainButton(onClick = action).semantics { selected = chosen },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MatchText(entry.name, query ?: "", style = Theme.text(17, FontWeight.Bold), color = Theme.inkStrong)
            val line = pickerContact(entry, query)
            if (line != null) MatchText(line, query ?: "", style = Theme.text(14), color = Theme.inkSoft, maxLines = 2) else Chip.missing(L("No contact yet"))
            val names = if (namesPets) entry.activePets.joinToString(", ") { it.name }.nonEmpty else null
            if (names != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph("paw-print", 14.dp, tint = Theme.inkStrong)
                    MatchText(names, query ?: "", style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong, maxLines = 1)
                }
            }
            note.nonEmpty?.let { Text(it, style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkStrong) }
        }
        val owed = entry.activity?.owedAmount ?: 0
        if (owed > 0) {
            Text(
                LF("Owes %@", Money.short(owed, entry.activity?.currency)),
                Modifier.background(Theme.coralWash, RoundedCornerShape(9.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                style = Theme.text(12.5, FontWeight.Bold), color = Theme.coralText, maxLines = 1,
            )
        }
        if (namesPets) ChoiceTick(on = chosen)
    }
}

// MARK: Their pets

@Composable
private fun PetButtons(
    entry: PickedClient,
    petIds: List<String>,
    query: String?,
    petNote: ((PickedPet) -> Pair<String, Boolean>?)?,
    open: Boolean,
    onUnfold: () -> Unit,
    canAddPet: Boolean,
    opening: Boolean,
    busy: Boolean,
    onAddPet: () -> Unit,
    onTap: (PickedPet) -> Unit,
) {
    val all = entry.activePets
    if (all.isEmpty()) {
        if (!canAddPet) {
            Text(L("This client has no pets yet."), style = Theme.text(14), color = Theme.inkSoft)
            return
        }
        Row(
            Modifier
                .height(44.dp)
                .dashedBorder(Theme.borderWidth, Theme.borderStrong, 22.dp, 5.dp, 4.dp)
                .plainButton(enabled = !busy, onClick = onAddPet)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (opening) CircularProgressIndicator(Modifier.size(16.dp), color = Theme.blue, strokeWidth = 2.dp) else Glyph("plus", 16.dp, tint = Theme.blue)
            Text(L("Add a pet"), style = Theme.text(15, FontWeight.Bold), color = Theme.blue)
        }
        return
    }
    // The pet that was searched for comes first, so it is never among the "+2".
    val ordered = if (query == null) all else all.sortedByDescending { pet -> matchParts(pet.name, query).any { it.second } }
    val whole = open || all.size <= PETS_SHOWN
    val list = if (whole) ordered else ordered.filterIndexed { index, pet -> index < PETS_SHOWN || pet.id in petIds }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowLayout(spacing = 8.dp) {
            for (pet in list) {
                val on = pet.id in petIds
                PetButton(pet, on = on, query = query ?: "", enabled = on || petNote?.invoke(pet)?.second != true) { onTap(pet) }
            }
            if (!whole) {
                Box(Modifier.height(44.dp).plainButton(label = L("Show more"), onClick = onUnfold).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text("+${all.size - list.size}", style = Theme.text(15, FontWeight.Bold), color = Theme.blue)
                }
            }
        }
        for (pet in list) petNote?.invoke(pet)?.let { (text, _) -> Text("${pet.name}: $text", style = Theme.text(13), color = Theme.inkSoft) }
    }
}

/** A pet as a button: its face and its name; chosen, filled blue with a check. */
@Composable
private fun PetButton(pet: PickedPet, on: Boolean, query: String, enabled: Boolean, action: () -> Unit) {
    val spoken = listOfNotNull(pet.name.nonEmpty, PickerSpecies.label(pet.petSpecies)).joinToString(", ")
    Row(
        Modifier
            .alpha(if (enabled) 1f else 0.5f)
            .height(46.dp)
            .plainButton(enabled = enabled, onClick = action)
            .clearAndSetSemantics {
                contentDescription = spoken
                selected = on
                role = Role.Button
                onClick { if (enabled) action(); enabled }
            }
            .background(if (on) Theme.blue else Theme.surface, CapsuleShape)
            .border(Theme.borderWidth, if (on) Theme.blue else Theme.borderSoft, CapsuleShape)
            .padding(start = 5.dp, end = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Box(Modifier.size(34.dp).background(Theme.onBlue, CircleShape), contentAlignment = Alignment.Center) { Glyph("check", 19.dp, tint = Theme.blue) }
        } else {
            PetAvatar(name = pet.name, species = pet.petSpecies, photoURL = pet.photoUrl, size = 34.dp)
        }
        MatchText(pet.name, if (on) "" else query, style = Theme.text(15.5, FontWeight.Bold), color = if (on) Theme.onBlue else Theme.inkStrong, maxLines = 1)
    }
}

/** The species' word (web getPetSpeciesLabel). */
object PickerSpecies {
    fun label(species: String?): String? = when (species?.lowercase()) {
        "dog" -> L("Dog")
        "cat" -> L("Cat")
        "bird" -> L("Bird")
        "rabbit" -> L("Rabbit")
        "fish" -> L("Fish")
        "reptile" -> L("Reptile")
        "rodent" -> L("Rodent")
        null, "" -> null
        else -> L("Other")
    }
}

/**
 * A text split where the searched words are, to mark them (web `lib/match-parts.ts`): without
 * accents or case, as the server searches ("jose" marks "José"), and always in the text's own
 * letters. Each folded letter remembers the letter it came from, since folding can change how
 * many there are.
 */
fun matchParts(text: String, query: String): List<Pair<String, Boolean>> {
    fun fold(value: String): String = CountryPicker.fold(value)
    val words = query.split(Regex("\\s+")).map { fold(it) }.filter { it.isNotEmpty() }
    if (words.isEmpty() || text.isEmpty()) return listOf(text to false)

    // Letters as whole code points (an emoji stays one).
    val letters = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        val next = text.offsetByCodePoints(i, 1)
        letters.add(text.substring(i, next))
        i = next
    }
    val folded = StringBuilder()
    val from = mutableListOf<Int>()
    letters.forEachIndexed { index, letter ->
        val plain = fold(letter)
        folded.append(plain)
        repeat(plain.length) { from.add(index) }
    }

    val hits = mutableSetOf<Int>()
    for (word in words) {
        if (word.length > folded.length) continue
        var at = 0
        while (at + word.length <= folded.length) {
            if (folded.regionMatches(at, word, 0, word.length)) {
                for (index in from[at]..from[at + word.length - 1]) hits.add(index)
                at += word.length
            } else {
                at += 1
            }
        }
    }

    val parts = mutableListOf<Pair<String, Boolean>>()
    letters.forEachIndexed { index, letter ->
        val hit = index in hits
        val last = parts.lastOrNull()
        if (last != null && last.second == hit) parts[parts.lastIndex] = (last.first + letter) to hit else parts.add(letter to hit)
    }
    return parts
}

/** The text with what was searched for marked on butter (web `Match`). */
@Composable
fun MatchText(
    text: String,
    query: String,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
) {
    val mark = Hue.butter.color.copy(alpha = 0.55f)
    Text(
        buildAnnotatedString {
            for ((part, hit) in matchParts(text, query)) {
                if (hit) withStyle(SpanStyle(background = mark)) { append(part) } else append(part)
            }
        },
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
