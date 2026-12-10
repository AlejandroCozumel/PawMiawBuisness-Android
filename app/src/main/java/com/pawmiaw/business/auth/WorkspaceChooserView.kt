package com.pawmiaw.business

import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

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

@Composable
fun NoWorkspaceView(modifier: Modifier = Modifier) {
    val workspace = Workspace.shared
    val session = SessionStore.shared
    val scope = rememberCoroutineScope()
    // The plans, in the app: the web's checkout makes the business (PlanPurchase).
    var choosingPlan by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }

    fun checkAgain() {
        checking = true
        // Finding the business takes this screen away.
        workspace.launch {
            try {
                val error = workspace.load(showLoading = false)
                if (error != null) {
                    if (error !is CancellationException) Toast.error(error)
                } else if (workspace.workspaces.isEmpty()) {
                    Toast.error(L("We didn’t find your business yet. If you just paid, wait a minute and check again. Don’t pay again."))
                }
            } finally {
                checking = false
            }
        }
    }

    if (choosingPlan) {
        AppSheet(onDismissRequest = { choosingPlan = false }) {
            OnboardPlansScreen(workspace = null, modifier = Modifier.sheetPresentation(setOf(PresentationDetent.large))) { choosingPlan = false }
        }
    }
    Box(modifier.fillMaxSize().background(Theme.canvas).statusBarsPadding()) {
        PageScroll(refresh = { workspace.load() }) {
            Column(
                Modifier.fillMaxWidth().padding(top = 40.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.business_mark),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(22.dp)),
                )
                WorkspaceInvitations(showNewBusiness = true, create = { choosingPlan = true })
                PMButton(L("I already did: check again"), variant = ButtonVariant.outline, fullWidth = true, isWorking = checking) { checkAgain() }
                PMButton(L("Sign out"), variant = ButtonVariant.outline, fullWidth = true) { scope.launch { session.signOut() } }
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
    showNewBusiness: Boolean = false,
    showEmpty: Boolean = false,
    reload: Int = 0,
    create: (() -> Unit)? = null,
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
            // Older servers still accept the invitation through its email link.
            if (e is APIError && e.status == 404) invitations = emptyList() else error = errorText(e)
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
                            joining = invitation.id
                            // Joining opens that business, which takes this screen away.
                            workspace.launch { join(invitation) }
                        }
                        PMButton(L("Decline"), variant = ButtonVariant.ghost, fullWidth = true, enabled = joining == null) { declining = invitation }
                    }
                }
            }
            if (showNewBusiness && create != null) {
                PMButton(L("Create my business"), variant = ButtonVariant.outline, fullWidth = true, action = create)
            }
        }
        showNewBusiness && create != null -> {
            Text(L("You don't work in a business yet"), style = Theme.titleFont, color = Theme.inkStrong, textAlign = TextAlign.Center)
            Text(
                L("Choose a plan to set up your business. If you were invited, sign in with the email the team invited."),
                style = Theme.bodyFont,
                color = Theme.inkSoft,
                textAlign = TextAlign.Center,
            )
            PMButton(L("Create my business"), systemImage = "sparkles", fullWidth = true, action = create)
        }
        showEmpty -> EmptyState(
            systemImage = "mail",
            title = L("No business invitations"),
            message = L("Invitations sent to your account will appear here."),
        )
    }
}
