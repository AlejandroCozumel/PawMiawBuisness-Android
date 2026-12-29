package com.pawmiaw.business

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.pawmiaw.business.places.PlacesTimeZonePicker
import com.pawmiaw.business.schedule.SchedDay
import com.pawmiaw.business.team.TeamHours
import com.pawmiaw.business.team.TeamRegion
import com.pawmiaw.business.team.TeamServiceCatalog
import com.pawmiaw.business.team.TeamServicesSection
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

//
//  The setup's page (iOS SetupView.swift): the same short header and one big button as every
//  drawer (`ProviderModal` as a page), its bars Plan · Money · Business · Services · Location ·
//  Spaces, and what is still missing said where the button will be. Shown by the gate in place
//  of the workspace until the server says setup is done; then the ready page (ReadyPage.kt).
//  Someone who can't edit the workspace reads "Your workspace is almost ready".
//

@Composable
fun OnboardSetupView(workspace: ProviderWorkspace, modifier: Modifier = Modifier) {
    val store = Workspace.shared
    val account = SessionStore.shared.user?.id ?: return
    val id = account + ":" + workspace.clinicId
    val model = androidx.lifecycle.viewmodel.compose.viewModel<OnboardSetupModel>(key = id + ":" + SetupSession.generation)
    model.draftKey = id
    LaunchedEffect(model, model.state != null) {
        if (model.state == null) return@LaunchedEffect
        var lastLogo: ByteArray? = null
        snapshotFlow { model.snapshot() to model.logo.value.data }.collect { (draft, image) ->
            if (model.state?.setupCompletedAt == null && SessionStore.shared.user?.id == account) {
                val edit = setupPrefs.edit().putString(id, Json.encodeToString(SetupDraft.serializer(), draft))
                if (image !== lastLogo) {
                    edit.putString("$id.logo", image?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) })
                    lastLogo = image
                }
                edit.apply()
            }
        }
    }
    val form = remember(workspace.clinicId) { FormState(inlineErrors = true) }
    var pickingZone by remember { mutableStateOf(false) }
    val canEdit = store.can(Permission.workspaceEdit)

    CompositionLocalProvider(LocalOnboarding provides true) {
        Box(modifier.fillMaxSize().background(Theme.surface).statusBarsPadding()) {
            val state = model.state
            val error = model.loadError
            when {
                !canEdit -> OnboardAlmostReady(workspace)
                state?.setupCompletedAt != null -> ReadyPage(workspace, state)
                state != null -> OnboardSetupPage(model, form) { pickingZone = true }
                error != null -> PageScroll {
                    ErrorState(message = error) { model.load() }
                    OnboardAccountButtons()
                }
                else -> LoadingState(modifier = Modifier.fillMaxSize())
            }
        }
    }
    LaunchedEffect(canEdit) { if (model.state == null && canEdit) model.viewModelScope.launch { model.load() } }
    // Presented from the setup's root, so the drafts never reset when it opens.
    if (pickingZone) {
        val device = java.util.TimeZone.getDefault().id
        AppSheet(onDismissRequest = { pickingZone = false }) {
            PlacesTimeZonePicker(
                selection = model.timezone,
                suggestions = listOfNotNull(model.suggestedZone, model.countryZone, device),
                notes = zoneNotes(model, device),
            ) { zone ->
                model.zoneTouched = true
                model.timezone = zone
                form.clear("timezone")
            }
        }
    }
}

private fun zoneNotes(model: OnboardSetupModel, device: String): Map<String, String> {
    val notes = linkedMapOf(device to L("This device’s time zone"))
    val country = model.state?.region?.country?.let { CountryPicker.name(it) }
    model.suggestedZone?.let { suggested ->
        notes[suggested] = country?.let { LF("Suggested for %@", it) } ?: L("Suggested by this device")
    }
    val zone = model.countryZone
    if (zone != null && notes[zone] == null && country != null) notes[zone] = country
    return notes
}

// MARK: The page

@Composable
private fun OnboardSetupPage(model: OnboardSetupModel, form: FormState, pickZone: () -> Unit) {
    val scope = model.viewModelScope
    var leaving by remember { mutableStateOf(false) }
    val page = model.page
    val title = when (page) {
        OnboardPage.money -> L("Country and money")
        OnboardPage.business -> L("Your business")
        OnboardPage.services -> L("Your services")
        OnboardPage.location -> L("Where and when")
        OnboardPage.spaces -> when {
            model.placeAreas.isNotEmpty() -> OnboardSetupModel.spaceWords(model.placeAreas).title
            model.hasVisits -> L("How you work")
            else -> L("Your stays")
        }
    }
    val missing = model.missing
    val saving = model.saving || model.readingSpaces
    LaunchedEffect(page) { form.errors = emptyMap() }
    CompositionLocalProvider(LocalModalAsPage provides true, LocalDismiss provides { leaving = true }) {
        ProviderModal(
            title, form = form, steps = setupSteps(page.bar), cancelTitle = L("Leave"),
            onBack = if (page == OnboardPage.money) null else ({ if (!model.busy) scope.launch { model.back() } }),
            primaryTitle = if (page == OnboardPage.spaces) L("Open my business") else L("Continue"),
            isWorking = saving, primaryHint = if (saving) null else missing?.second,
            onHint = { missing?.first?.let(form::scrollTo) },
            onPrimary = { if (!model.busy) scope.launch { model.next(form) } },
        ) {
            Disabled(model.saving) {
                when (page) {
                    OnboardPage.money -> OnboardMoneyPage(model, form)
                    OnboardPage.business -> OnboardBusinessPage(model, form)
                    OnboardPage.services -> OnboardServicesPage(model, form)
                    OnboardPage.location -> OnboardLocationPage(model, form, pickZone)
                    OnboardPage.spaces -> OnboardSpacesPage(model, form)
                }
            }
        }
    }
    if (leaving) OnboardLeaveSheet { leaving = false }
}

internal fun setupSteps(index: Int) = ModalSteps(listOf(L("Plan"), L("Money"), L("Business"), L("Services"), L("Location"), L("Spaces")), index)

/** "Finish later?": what is saved stays; the ways out are signing out or another business. */
@Composable
internal fun OnboardLeaveSheet(close: () -> Unit) {
    val store = Workspace.shared
    val session = SessionStore.shared
    AppSheet(onDismissRequest = close) {
        ProviderModal(
            L("Finish later?"), subtitle = L("What you saved stays. You'll come back to this step."), systemImage = "clock",
            cancelTitle = L("Keep going"), showsBody = false,
            secondaryActions = listOfNotNull(
                if (store.workspaces.size > 1) ModalAction(L("Choose another business"), icon = "arrow-left-right") { close(); store.leaveToChooser() } else null,
                ModalAction(L("Sign out"), icon = "log-out") { close(); store.launch { session.signOut() } },
            ),
        )
    }
}

@Composable
private fun OnboardAccountButtons() {
    val store = Workspace.shared
    val session = SessionStore.shared
    val scope = rememberCoroutineScope()
    if (store.workspaces.size > 1) {
        PMButton(L("Choose another business"), systemImage = "arrow-left-right", variant = ButtonVariant.outline, fullWidth = true) { store.leaveToChooser() }
    }
    PMButton(L("Sign out"), systemImage = "log-out", variant = ButtonVariant.ghost, fullWidth = true) { scope.launch { session.signOut() } }
}

/** Everyone but whoever edits the workspace (web provider-setup.tsx). */
@Composable
private fun OnboardAlmostReady(workspace: ProviderWorkspace) {
    val store = Workspace.shared
    val scope = rememberCoroutineScope()
    PageScroll(refresh = { store.load() }) {
        OnboardWordmark(28.dp)
        Card(padding = 20.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon = "wrench", accent = Theme.blue, size = 44.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(L("Your workspace is almost ready"), style = Theme.heading(22), color = Theme.inkStrong)
                    Text(workspace.name, style = Theme.text(14, FontWeight.Medium), color = Theme.inkSoft)
                }
            }
            Text(
                L("Your workspace owner needs to finish setting it up: the business, money, main location and how you work. You can return here once setup is complete."),
                style = Theme.text(15),
                color = Theme.inkSoft,
            )
            PMButton(L("Check again"), variant = ButtonVariant.outline, fullWidth = true) { scope.launch { store.load() } }
        }
        OnboardAccountButtons()
    }
}

// MARK: - The page's layout

/** The page's one short line, at its top. */
@Composable
fun OnboardLine(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth(), style = Theme.text(15), color = Theme.inkSoft)
}

/**
 * A page's questions: one column on a phone, two where there is room (a tablet, an open folding
 * phone). One layout for both, so unfolding never loses what is being typed.
 */
@Composable
fun OnboardColumns(trailing: (@Composable () -> Unit)? = null, leading: @Composable () -> Unit) {
    if (trailing == null) {
        FormFlow { leading() }
        return
    }
    Layout({
        FormFlow { leading() }
        FormFlow { trailing() }
        StitchedDivider()
    }, Modifier.fillMaxWidth()) { items, constraints ->
        val wide = constraints.maxWidth >= 660.dp.roundToPx()
        val gap = if (wide) 40.dp.roundToPx() else 24.dp.roundToPx()
        val width = if (wide) (constraints.maxWidth - gap) / 2 else constraints.maxWidth
        val (first, second) = items.take(2).map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val rule = items[2].measure(Constraints(minWidth = width, maxWidth = width))
        if (wide) {
            layout(constraints.maxWidth, maxOf(first.height, second.height)) {
                first.placeRelative(0, 0)
                second.placeRelative(width + gap, 0)
            }
        } else if (second.height == 0) {
            layout(constraints.maxWidth, first.height) { first.placeRelative(0, 0) }
        } else {
            layout(constraints.maxWidth, first.height + gap * 2 + rule.height + second.height) {
                first.placeRelative(0, 0)
                rule.placeRelative(0, first.height + gap)
                second.placeRelative(0, first.height + gap * 2 + rule.height)
            }
        }
    }
}

/** A quiet link at the end of a question's title ("Change", "Edit hours"). */
@Composable
fun OnboardLink(title: String, label: String? = null, action: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).plainButton(label = label, onClick = action), contentAlignment = Alignment.Center) {
        Text(title, style = Theme.text(14, FontWeight.Bold), color = Theme.blueText)
    }
}

// MARK: - Money: the country, and what comes with it

@Composable
private fun OnboardMoneyPage(model: OnboardSetupModel, form: FormState) {
    // A new currency brings its own alert; the one it starts with is already right.
    val seenCurrency = remember { arrayOf(model.currency.value) }
    LaunchedEffect(model.currency.value) {
        if (seenCurrency[0] != model.currency.value) {
            seenCurrency[0] = model.currency.value
            model.suggestAlert()
        }
    }
    Disabled(model.state?.canEditRegion == false) {
        OnboardColumns(trailing = {
            if (model.country.value.isNotEmpty()) {
                if (model.editingMoney) OnboardMoneyFields(model, form) else OnboardMoneySummary(model)
            }
        }) {
            FormBlock(hue = Hue.mint, title = L("Where is your business?"), systemImage = "earth") {
                CountryField(code = model.country.value, key = "country", form = form) {
                    model.pick(it)
                    form.clear("country")
                }
            }
        }
    }
}

@Composable
private fun OnboardMoneySummary(model: OnboardSetupModel) {
    FormBlock(question = FormQuestion.price, title = L("We’ll use"), action = { OnboardLink(L("Change")) { model.editingMoney = true } }) {
        val tax = if ((model.taxBps ?: 0) > 0) LF(if (model.included.value) "%@, included in your prices" else "%@, added to your prices", model.tax.value + "%") else "0%"
        FormFacts(listOf(
            FormFact(L("Currency"), value = model.currency.value, icon = "coins"),
            FormFact(L("Sales tax"), value = tax, icon = "percent"),
            FormFact(L("Emails to clients"), value = if (model.language.value == "es") "Español" else "English", icon = "mail"),
        ))
        OnboardFixedNote(model)
    }
}

@Composable
private fun OnboardFixedNote(model: OnboardSetupModel) {
    Text(
        if (model.currencyLocked) LF("Your bills are in %@, so it no longer changes.", model.currency.value) else L("The currency is fixed after your first bill."),
        style = Theme.text(13), color = Theme.inkSoft,
    )
}

@Composable
private fun OnboardMoneyFields(model: OnboardSetupModel, form: FormState) {
    FormBlock(question = FormQuestion.price, title = L("We’ll use")) {
        if (model.currencyLocked) {
            FormFacts(listOf(FormFact(L("Currency"), value = model.currency.value, icon = "lock")))
        } else {
            val options = (TeamRegion.currencies + model.countries.mapNotNull { it.currency } + model.currency.value).toSet().sorted().map { it to it }
            MenuField(label = L("Currency"), options = options, selection = model.currency, key = "currency", form = form, icon = "coins")
        }
        OnboardFixedNote(model)
        PMTextField(L("Sales tax"), text = model.tax, key = "tax", form = form, hint = L("The usual rate. 0 if you don’t charge it."), keyboard = KeyboardType.Decimal, suffix = "%")
        ToggleRow(
            title = L("My prices already include tax"),
            subtitle = if (model.included.value) L("A price of 100 is what the client pays.") else L("The tax is added on top of each price."),
            isOn = model.included,
        )
        FormField(label = L("Emails to clients"), key = "language", form = form) {
            ChoiceCards(options = listOf(Triple("es", "Español", null), Triple("en", "English", null)), selection = model.language)
        }
    }
}

// MARK: - Business: its name, what it offers, how to reach it, and you

@Composable
private fun OnboardBusinessPage(model: OnboardSetupModel, form: FormState) {
    OnboardColumns(trailing = {
        FormBlock(question = FormQuestion.contact, title = L("How families reach you")) {
            PMTextField(L("Email"), text = model.email, key = "email", form = form, keyboard = KeyboardType.Email, capitalization = KeyboardCapitalization.None)
            PhoneField(L("Phone"), phone = model.phone, key = "phone", form = form, optional = true)
        }
        if (model.person != null) {
            FormBlock(question = FormQuestion.who, title = L("You")) {
                PMTextField(L("Your name"), text = model.personName, key = "personName", form = form, capitalization = KeyboardCapitalization.Words)
                PhoneField(L("Your phone"), phone = model.personPhone, key = "personPhone", form = form, optional = true)
            }
        }
    }) {
        FormBlock(hue = Hue.butter, title = L("Name and logo"), systemImage = "store") {
            PMTextField(L("Business name"), text = model.name, key = "name", form = form, prompt = L("e.g. Veterinaria Sol"), capitalization = KeyboardCapitalization.Words)
            PhotoField(
                label = L("Your logo"),
                currentURL = model.state?.business?.logoUrl,
                draft = model.logo,
                shape = PhotoField.Shape.rounded,
                addTitle = L("Add a logo"),
                changeTitle = L("Change logo"),
                removeTitle = L("Remove the logo"),
                removedNote = L("The logo is removed when you continue."),
                cut = PhotoCut.logo,
            )
        }
        FormBlock(hue = Hue.lavender, title = L("What do you offer?"), systemImage = "paw-print") { OnboardOffers(model, form) }
    }
}

@Composable
private fun OnboardOffers(model: OnboardSetupModel, form: FormState) {
    val cards = model.catalog?.categories ?: emptyList()
    val roomy = LocalConfiguration.current.screenWidthDp >= 600
    // Large text: one a row, so no word is cut in two.
    val minimum = if (LocalDensity.current.fontScale >= 1.6f) 260.dp else if (roomy) 200.dp else 140.dp
    FilledGrid(minimum = minimum, stretch = true, modifier = Modifier.formScrollTarget("categories", form)) {
        cards.forEach { card ->
            key(card.id) {
                FormChoice(
                    title = card.label ?: card.id, detail = if (roomy) card.description else null, icon = TeamServicesSection.icon(card.id), hue = Hue.category(card.id),
                    selected = model.categories.contains(card.id), multiple = true, invalid = form.error("categories") != null, markOver = true,
                    onSelect = {
                        model.toggle(card.id)
                        form.clear("categories")
                    },
                )
            }
        }
    }
    form.error("categories")?.let { FieldError(it) }
}

// MARK: - Services: what is ticked, how long it takes and what it costs

@Composable
private fun OnboardServicesPage(model: OnboardSetupModel, form: FormState) {
    val kinds = (model.catalog?.categories ?: emptyList()).map { it.id }.filter { it in model.categories }
    // Stays have no usual ones to tick.
    OnboardLine(if (kinds.all { it in OnboardSetupModel.stayOnly }) L("Prices can wait.") else L("We ticked the usual ones. Prices can wait."))
    val (first, second) = onboardHalves(kinds) { model.catalogServices(it).size }
    OnboardColumns(trailing = if (second.isEmpty()) null else ({ second.forEach { key(it) { OnboardKind(model, form, it) } } })) {
        first.forEach { key(it) { OnboardKind(model, form, it) } }
    }
}

/** The kinds in order, cut where the two columns come out closest in length. */
internal fun onboardHalves(kinds: List<String>, size: (String) -> Int): Pair<List<String>, List<String>> {
    if (kinds.size < 2) return kinds to emptyList()
    val sizes = kinds.map { size(it) + 2 }
    val all = sizes.sum()
    val cut = (1 until kinds.size).minBy { kotlin.math.abs(all - 2 * sizes.take(it).sum()) }
    return kinds.take(cut) to kinds.drop(cut)
}

@Composable
private fun OnboardKind(model: OnboardSetupModel, form: FormState, id: String) {
    val error = form.error("services-$id")
    val shape = RoundedCornerShape(Theme.boxRadius)
    FormBlock(
        hue = Hue.category(id), title = model.categoryName(id), systemImage = TeamServicesSection.icon(id),
        hint = if (id in OnboardSetupModel.stayOnly) L("Nights and days are set in Stays. Tick only what you also book as a visit.") else null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .formScrollTarget("services-$id", form)
                .clip(shape)
                .border(Theme.borderWidth, if (error == null) Theme.borderSoft else Theme.destructive, shape),
        ) {
            model.catalogServices(id).forEachIndexed { index, service ->
                key(service.id) {
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.borderSoft))
                    OnboardServiceRow(model, service) { form.clear("services-$id") }
                }
            }
        }
        error?.let { FieldError(it) }
    }
}

/**
 * One service in one line: its tick, its name, and for a ticked one "1 h · Add price", which opens
 * its length and price under it (one open at a time).
 */
@Composable
private fun OnboardServiceRow(model: OnboardSetupModel, service: TeamServiceCatalog.Service, touched: () -> Unit) {
    val draft = model.services[service.id]
    val ticked = draft?.offered ?: false
    val minutes = draft?.minutes ?: service.defaultMinutes
    val open = ticked && model.expanded == service.id
    val currency = model.state?.region?.currency
    Column(Modifier.fillMaxWidth().background(if (ticked) Theme.wash(Hue.sky.color, 14.0) else Theme.surface).padding(horizontal = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .plainButton(role = Role.Checkbox) {
                        model.setService(service, offered = !ticked)
                        if (open) model.expanded = null
                        touched()
                    }
                    .semantics { selected = ticked }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tick(on = ticked, style = Tick.Style.checkbox)
                Text(service.label, Modifier.weight(1f), style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
            }
            if (ticked) {
                val turn by animateFloatAsState(if (open) 180f else 0f, label = "service")
                val price = draft?.price ?: 0
                Row(
                    Modifier.heightIn(min = 52.dp).widthIn(min = 48.dp).plainButton(label = LF("Length and price of %@", service.label)) { model.expanded = if (open) null else service.id },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(SchedDay.duration(minutes), style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkSoft, maxLines = 1)
                        Text(
                            if (price > 0) Money.short(price, currency) else L("Add price"),
                            style = Theme.text(13, FontWeight.Bold), color = if (price > 0) Theme.inkStrong else Theme.blueText, maxLines = 1,
                        )
                    }
                    Glyph("chevron-down", 16.dp, tint = Theme.inkSoft, modifier = Modifier.rotate(turn))
                }
            }
        }
        AnimatedVisibility(open) {
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                MenuField(
                    label = L("Duration"),
                    options = TeamHours.withSaved(TeamHours.durationOptions, minutes).map { it to SchedDay.duration(it) },
                    selection = stateOf({ minutes }) { model.setService(service, minutes = it) },
                    modifier = Modifier.weight(1f),
                )
                MoneyField(
                    label = L("Price"),
                    cents = stateOf({ model.services[service.id]?.price }) { model.setService(service, price = OnboardSetupModel.PriceChange(it)) },
                    optional = true, currency = currency,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
