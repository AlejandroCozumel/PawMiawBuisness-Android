package com.pawmiaw.business.clients

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import com.pawmiaw.business.team.TeamRole
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.coroutines.cancellation.CancellationException

//
//  ClientsAccessLog.kt (iOS ClientsAccessLog.swift)
//
//  "Who opened this history" (docs/patient-access.md in PawMiawIos), folded on the chart's
//  Details for owners and admins: each person, when, where in the app and why they could.
//  Twenty at a time, newest first. Never on the history opened from a visit, which is only read.
//

/** Who opened a pet's history (`GET …/access-log`). */
@Serializable
data class ClientsAccessEntry(
    val id: String,
    /** Null once they left the team. */
    val memberId: String? = null,
    val name: String? = null,
    /** Their role when they opened it. */
    val role: String? = null,
    val source: String? = null,
    val reason: String? = null,
    val openedAt: String? = null,
)

@Serializable
data class ClientsAccessPage(
    val items: List<ClientsAccessEntry>,
    val nextCursor: String? = null,
)

/** The log's words. */
object ClientsAccessText {
    /** Someone who left keeps the name they had. */
    fun name(entry: ClientsAccessEntry): String =
        entry.name.nonEmpty ?: if (entry.memberId == null) L("Someone no longer on the team") else L("Unnamed")

    fun source(source: String?): String? = when (source) {
        "chart" -> L("Chart")
        "record" -> L("A record")
        "file" -> L("A file")
        "olfato" -> "Olfato AI"
        else -> null
    }

    fun reason(reason: String?): String? = when (reason) {
        "all" -> L("Sees every patient")
        "own" -> L("One of their clients")
        "care" -> L("In their care")
        "work" -> L("Their record or their work")
        else -> null
    }

    /** "Veterinario · Expediente · Lo tiene a su cargo"; what this version doesn't know is left out. */
    fun line(entry: ClientsAccessEntry): String =
        listOfNotNull(entry.role.nonEmpty?.let { TeamRole.label(it) }, source(entry.source), reason(entry.reason)).joinToString(" · ")

    /** The next page after the ones shown, each line once. */
    fun joined(shown: List<ClientsAccessEntry>, next: List<ClientsAccessEntry>): List<ClientsAccessEntry> =
        (shown + next).distinctBy { it.id }
}

@Composable
fun ClientsAccessLogCard(clientId: String, petId: String, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<ClientsAccessEntry>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val chevron by animateFloatAsState(if (open) 180f else 0f, tween(200), label = "chevron")

    suspend fun load(more: Boolean) {
        if (loading) return
        loading = true
        try {
            val page: ClientsAccessPage = API.get(
                "/provider-clients/$clientId/pets/$petId/access-log",
                mapOf("limit" to "20", "cursor" to if (more) cursor else null),
            )
            items = ClientsAccessText.joined(if (more) items else emptyList(), page.items)
            cursor = page.nextCursor
            error = null
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorText(e)
        } finally {
            loading = false
        }
    }

    Column(modifier.fillMaxWidth().clientsChartBox()) {
        val state = if (open) L("Open@folded") else L("Closed@folded")
        Row(
            Modifier
                .fillMaxWidth()
                .semantics { stateDescription = state }
                .plainButton {
                    open = !open
                    if (open && !loaded) scope.launch { load(more = false) }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(Theme.wash(Theme.aqua, 18.0), CircleShape), contentAlignment = Alignment.Center) {
                Glyph("eye", 16.dp, tint = Theme.blue)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(L("Who opened this history"), style = Theme.heading(18), color = Theme.inkStrong)
                Text(L("Only the owner and admins see this."), style = Theme.text(14), color = Theme.inkSoft)
            }
            Glyph("chevron-down", 16.dp, tint = Theme.inkSoft, modifier = Modifier.rotate(chevron))
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200)) + expandVertically(tween(200)),
            exit = fadeOut(tween(200)) + shrinkVertically(tween(200)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                RowDivider()
                val failure = error
                if (items.isEmpty()) {
                    when {
                        failure != null && !loading -> ErrorState(message = failure) { load(more = false) }
                        loaded && !loading -> Text(
                            L("Nobody has opened it since this log started."),
                            Modifier.fillMaxWidth().padding(16.dp),
                            style = Theme.text(14), color = Theme.inkSoft, textAlign = TextAlign.Center,
                        )
                        else -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = Theme.blue, strokeWidth = 2.dp)
                        }
                    }
                } else {
                    items.forEachIndexed { index, entry ->
                        if (index > 0) RowDivider()
                        AccessRow(entry)
                    }
                    if (cursor != null || failure != null) {
                        RowDivider()
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (failure != null) Text(failure, style = Theme.text(14), color = Theme.destructive, textAlign = TextAlign.Center)
                            PMButton(
                                if (failure == null) L("Show more") else L("Try again"),
                                variant = ButtonVariant.outline, size = ButtonSize.compact, isWorking = loading,
                            ) { scope.launch { load(more = cursor != null) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessRow(entry: ClientsAccessEntry) {
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                ClientsAccessText.name(entry), Modifier.weight(1f).alignByBaseline(),
                style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong,
            )
            Text(DateText.dayTime(entry.openedAt), Modifier.alignByBaseline(), style = Theme.text(12).monospacedDigit(), color = Theme.inkSoft)
        }
        Text(ClientsAccessText.line(entry), style = Theme.text(12), color = Theme.inkSoft)
    }
}
