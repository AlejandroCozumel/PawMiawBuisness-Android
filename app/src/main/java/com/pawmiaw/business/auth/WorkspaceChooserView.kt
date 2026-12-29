package com.pawmiaw.business

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawmiaw.business.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

//
//  Choose a business, join a team, or start setting up a new business.
//  iOS WorkspaceChooserView.swift.
//

@Composable
fun WorkspaceChooserView(modifier: Modifier = Modifier) {
    val workspace = Workspace.shared
    val session = SessionStore.shared
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxSize().background(Theme.canvas).statusBarsPadding()) {
        // The navigation stack's large title (iOS `.navigationTitle(L("Businesses"))`).
        Text(
            L("Businesses"),
            style = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 34.sp),
            color = Theme.inkStrong,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp).semantics { heading() },
        )
        Box(Modifier.weight(1f)) {
            PageScroll(refresh = { workspace.load() }) {
                Text(L("Which business are you working in?"), style = Theme.titleFont, color = Theme.inkStrong)
                workspace.workspaces.forEach { item ->
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = if (pressed) 0.6f else 1f }
                            .clip(RoundedCornerShape(Theme.cardRadius))
                            .clickable(interactionSource = source, indication = null, role = Role.Button) { scope.launch { workspace.choose(item) } }
                    ) {
                        Card {
                            ListRow(
                                title = item.name,
                                subtitle = WorkspaceRole.label(item.role),
                                detail = item.address,
                                showsChevron = true,
                                leading = { Avatar(name = item.name, imageURL = item.logoUrl, size = 48.dp) },
                            )
                        }
                    }
                }
                WorkspaceInvitations()
                PMButton(L("Sign out"), variant = ButtonVariant.outline, fullWidth = true) { scope.launch { session.signOut() } }
            }
        }
    }
}

/** No business yet: the invitations waiting first, then the two ways to start. */
@Composable
fun NoWorkspaceView(modifier: Modifier = Modifier) {
    val workspace = Workspace.shared
    val session = SessionStore.shared
    val scope = rememberCoroutineScope()
    // The plans, for someone whose Free business is already another one.
    var choosingPlan by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    // Bumped by "Check again": the invitations are read again.
    val checks = remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    if (choosingPlan) AppSheet(onDismissRequest = { choosingPlan = false }) {
        OnboardPlansScreen(workspace = null) { choosingPlan = false }
    }

    /** The business opens on Free, and setup starts; what else it may have is asked once it is ready. */
    fun openBusiness() {
        if (opening) return
        opening = true
        // Opening it takes this screen away, so the work is the workspace's.
        workspace.launch {
            try {
                API.post<JsonElement>("/provider-subscriptions/free", mapOf("newWorkspace" to true))
                workspace.load(showLoading = false)?.let { Toast.error(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? APIError)?.code == "free_plan_used") choosingPlan = true else Toast.error(e)
            } finally {
                opening = false
            }
        }
    }
    CompositionLocalProvider(LocalOnboarding provides true, LocalModalAsPage provides true) {
        PlanHeroPage(
            art = PlanArt.crew, title = L("Let's get you set up"), modifier = modifier,
            linkTitle = L("Sign out"), onLink = { scope.launch { session.signOut() } },
        ) {
            WorkspaceInvitations(reload = checks.intValue)
            FilledGrid(minimum = 320.dp, stretch = true) {
                OnboardTile(L("Open my business"), "store", Hue.sky, detail = L("Start free. No card."), isWorking = opening) { openBusiness() }
                val shape = RoundedCornerShape(Theme.boxRadius)
                Row(
                    Modifier.fillMaxWidth().background(Theme.surface, shape).border(Theme.borderWidth, Theme.borderSoft, shape).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    FormMark("users-round", hue = Hue.lavender, size = 48.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(L("Join a team"), style = Theme.heading(18), color = Theme.inkStrong)
                        Text(LF("Ask them to invite %@. The invitation shows up here.", session.user?.email.orEmpty()), style = Theme.text(14), color = Theme.inkSoft)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnboardLink(L("Check again")) {
                                if (checking) return@OnboardLink
                                checking = true
                                checks.intValue++
                                scope.launch {
                                    try {
                                        workspace.load(showLoading = false)?.let { Toast.error(it) }
                                    } finally {
                                        checking = false
                                    }
                                }
                            }
                            if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Theme.inkSoft)
                        }
                    }
                }
            }
        }
    }
}

@Serializable
private data class WorkspaceInvitation(
    val id: String,
    val workspaceName: String,
    val role: String,
    val inviterName: String? = null,
    val expiresAt: String? = null,
    /** Where they would work (empty or missing: every location). */
    val locationNames: List<String>? = null,
)

@Composable
fun WorkspaceInvitationsScreen(modifier: Modifier = Modifier) {
    // What a pull reads again.
    val reload = remember { mutableIntStateOf(0) }
    providerPage(L("Business invitations"), root = true, modifier = modifier) {
        PageScroll(refresh = { reload.intValue += 1 }) { WorkspaceInvitations(showEmpty = true, reload = reload.intValue) }
    }
}

/** The invitations to join a team sent to this account, each joined from here. */
@Composable
private fun WorkspaceInvitations(
    showEmpty: Boolean = false,
    reload: Int = 0,
) {
    val workspace = Workspace.shared
    var invitations by remember { mutableStateOf<List<WorkspaceInvitation>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf<String?>(null) }
    var declining by remember { mutableStateOf<WorkspaceInvitation?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        error = null
        try {
            invitations = API.get<List<WorkspaceInvitation>>("/provider-workspace-invitations/mine")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = L("We couldn't read your invitations.")
        }
    }

    suspend fun join(invitation: WorkspaceInvitation) {
        try {
            val joined: ProviderWorkspace = API.post("/provider-workspace-invitations/${invitation.id}/accept", emptyMap())
            workspace.openJoinedBusiness(joined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Its plan has no free user: the plan's sheet, saying whom to ask (PlanLimitSheet.kt).
            val full = PlanLimit.from(e)?.takeIf { it.code == "seat_limit_reached" }
            if (full != null) PlanLimitCenter.show(full.copy(foreign = true, askName = invitation.inviterName))
            else Toast.error(errorText(e))
            if (e is APIError && e.status == 404) load()
        } finally {
            joining = null
        }
    }

    LaunchedEffect(reload) { load() }

    declining?.let { invitation ->
        AppSheet(onDismissRequest = { declining = null }) {
            ConfirmSheet(
                title = LF("Decline the invitation from %@?", invitation.workspaceName),
                message = L("If you change your mind, the team has to invite you again."),
                confirmTitle = L("Decline"), destructive = true,
            ) {
                API.send("POST", "/provider-workspace-invitations/${invitation.id}/decline", emptyMap())
                Toast.show(L("Invitation declined."))
                scope.launch {
                    delay(400)
                    load()
                }
            }
        }
    }
    val failed = error
    val list = invitations
    when {
        failed != null -> ErrorState(message = failed, retry = { load() })
        list == null -> LoadingState()
        list.isNotEmpty() -> {
            PageSection(L("Business invitations")) {
                list.forEach { invitation ->
                    Card {
                        ListRow(
                            title = invitation.workspaceName,
                            subtitle = WorkspaceRole.label(invitation.role),
                            detail = listOfNotNull(
                                invitation.inviterName?.let { LF("Invited by %@", it) },
                                invitation.locationNames?.takeIf { it.isNotEmpty() }?.let { LF("At %@", it.joinToString(", ")) },
                                invitation.expiresAt?.let { LF("Expires %@", DateText.date(it)) },
                            ).joinToString(" · "),
                            leading = { Avatar(name = invitation.workspaceName, size = 44.dp) },
                        )
                        PMButton(L("Join team"), fullWidth = true, isWorking = joining == invitation.id, enabled = joining == null) {
                            if (joining != null) return@PMButton
                            joining = invitation.id
                            // Joining opens that business, which takes this screen away.
                            workspace.launch { join(invitation) }
                        }
                        PMButton(L("Decline"), variant = ButtonVariant.ghost, fullWidth = true, enabled = joining == null) { declining = invitation }
                    }
                }
            }
        }
        showEmpty -> EmptyState(
            systemImage = "mail",
            title = L("No business invitations"),
            message = L("Invitations sent to your account will appear here."),
        )
    }
}
