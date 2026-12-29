# PawMiaw Business Android — porting rules

Android (Jetpack Compose) port of the iOS business app at `~/code/PawMiawNegocios`
(`PawMiawNegocios/`, pushed as PawMiawBuisness-iOS 74221cd), which itself mimics the web's
provider workspace (`~/code/pawmiaw-web/src/routes/provider*.tsx`). Same backend
(`~/code/paw-miaw-backend`). The goal: **the same screens, sheets, words and look as the iOS
business app, screen by screen, sheet by sheet.** Read `~/code/PawMiawNegocios/design/WEB-DESIGN-SPEC.md`
and `design/IOS-DESIGN-KIT.md` for why things look the way they do.

Never edit `~/code/PawMiawNegocios` or `~/code/PawMiawIos` (read only). Never boot an emulator
or simulator yourself; verify by building.

## Build

```bash
cd <your copy of the repo>
./gradlew :app:compileDebugKotlin --offline -q
```
Dependencies are cached; `--offline` is right. Done means this passes with no errors in your files.

## Layout and packages

- One Swift file → one Kotlin file with the same name (`SchedBookingSheet.swift` →
  `SchedBookingSheet.kt`). A Swift file over ~1,500 lines may be split in two Kotlin files
  (`Components.kt`, `Components2.kt`); say so at the top.
- Foundation (`core/`, `workspace/`, `design/`, `auth/`, `app/`): `package com.pawmiaw.business`.
- Modules: folder `app/src/main/java/com/pawmiaw/business/modules/<module>/`, package
  `com.pawmiaw.business.<module>` (lowercase: `clients`, `home`, `hospital`, `inbox`, `money`,
  `places`, `records`, `schedule`, `search`, `services`, `stays`, `stock`, `team`).
  Every module file starts with:
  ```kotlin
  package com.pawmiaw.business.clients

  import com.pawmiaw.business.*
  // and the other modules it uses, e.g.
  import com.pawmiaw.business.schedule.*
  ```
- Each module has `Strings.kt` with its own `L`/`LF`/`LP` reading the module's table first
  (iOS reads `<Module>.strings` by `#fileID`). A same-package function beats a star import, so
  inside the module `L("…")` is the module's:
  ```kotlin
  package com.pawmiaw.business.clients
  import com.pawmiaw.business.LocalizationManager
  import com.pawmiaw.business.localized
  fun L(key: String): String = localized(key, "Clients")
  fun LF(key: String, vararg arguments: Any?): String = LocalizationManager.format(L(key), arguments)
  fun LP(count: Int, one: String, other: String): String = LocalizationManager.format(L(if (count == 1) one else other), arrayOf(count))
  ```
  The tables are already in `app/src/main/assets/i18n/{es,en}/<Module>.json`, generated from the
  iOS `.strings`. **Use the same English keys as the Swift, character for character** (curly
  quotes, `…`, `%@`, `%d` included) — that is how the Spanish shows. Never hard-code visible text.
- Avoid `internal` (one Gradle module): use public, or `private` for file scope. Two private
  classes with the same name in one package clash: prefix with the file name only if the compiler says so.

## Keep Swift names

Types, functions, properties, enum cases and parameters keep their Swift names (lowerCamel enum
cases included: `ProviderState.done`), so a name searched finds both sides. A SwiftUI
`struct Foo: View` with `init(a:b:content:)` becomes `@Composable fun Foo(a: …, b: …, modifier: Modifier = Modifier, content: @Composable () -> Unit)`:
**same parameter names, same order, same defaults**, `modifier` after the Swift parameters and
before trailing lambdas, the `@ViewBuilder` content last. Unlabelled Swift parameters (`_ title:`)
keep their position and get the name used inside the Swift body.

## Mapping

| iOS | Android (already built) |
|---|---|
| `L("Key")`, `LF("Key %@", x)` | same (module-local in modules, see above) |
| `Theme.inkStrong`, `.surface`, `.blue`, `.canvas`… | same names on `Theme` (adaptive ones are `@Composable` getters; outside composition `Theme.inkStrongPair.resolve(dark)`) |
| `Theme.text(15, weight: .bold)` / `Theme.heading(22)` | `style = Theme.text(15, FontWeight.Bold)` / `Theme.heading(22)` (`.heavy`/`.black` → `FontWeight.ExtraBold`) |
| `Theme.wash(x, 14)` / `Theme.mix(a, 40, with: b)` | `Theme.wash(x, 14.0)` / `Theme.mix(a, 40.0, b)` |
| `.cardShadow()` | `Modifier.cardShadow(shape)` |
| `ProviderState`, `Hue`, `ChipTone` | same (enums / sealed class) |
| `Glyph("calendar", size: 16)`, `GlyphLabel` | `Glyph("calendar", 16.dp, tint = …)` (colour from `LocalContentColor` when no tint) |
| `Image("Wordmark")` / `Image("OlfatoFace")` | `painterResource(R.drawable.wordmark)` / `rememberAsyncImagePainter("file:///android_asset/img/OlfatoFace.svg")` (coil-svg) |
| `.foregroundStyle(c)` on text | `color = c`; on a group: `CompositionLocalProvider(LocalContentColor provides c)` |
| points | dp / sp 1:1 |
| `Workspace` (`@EnvironmentObject`) | `Workspace.shared` (Compose state inside) |
| `SessionStore` | `SessionStore.shared` |
| `LocalizationManager.shared` | `LocalizationManager` |
| `API.get/post/put/patch/delete` | `API.get<T>(path, query)`, `API.post<T>(path, body: Map)`, `API.postJson<T, B>(path, json)`, `put/putJson`, `patch/patchJson`, `delete<T>`, `API.send(method, path, body)` (no answer), `API.upload`, `API.multipart`, `API.download(path, query, fileName, ext)` → `File` |
| `JSONValue` | `JSONValue` = `JsonElement` with `["key"]`, `.string`, `.double`, `.int`, `.bool`, `.array`, `.obj`, `.isNull` |
| `APIError`, `errorText(error)` | same |
| `Page<T>` | `Page<T>` (`items`, `total`, `hasMore`) |
| `Codable` struct | `@Serializable data class`, same property names; `CodingKeys` → `@SerialName`; optionals nullable `= null`; custom `init(from:)` → custom `KSerializer` or decode from `JsonObject` with the same fallbacks. Unknown keys are ignored (`API.json`). |
| `Date` / `TimeZone` / `Calendar` | `java.time.Instant` / `ZoneId` / `java.time` (`LocalDate`, `ZonedDateTime`) on `Workspace.shared.timeZone` |
| `Money.format(cents)`, `DateText.*`, `NameText.*`, `.nonEmpty` | same (`core/Formatting.kt`) |
| `ObservableObject` + `@Published` | class with `var x by mutableStateOf(...)`; `@StateObject` → `remember { Foo() }` |
| `@State` | `var x by remember { mutableStateOf(...) }` |
| `@Binding var x: T` | parameter `x: MutableState<T>` (caller passes `remember { mutableStateOf(...) }` or `stateOf(get, set)` from `design/Binding.kt`) |
| `.task { }` / `.task(id:)` / `.onAppear` | `LaunchedEffect(Unit)` / `LaunchedEffect(id)` |
| `.onChange(of: x)` | `LaunchedEffect(x)` (skip the first run when Swift does) |
| `.onReceive(.pawMiawDataChanged)` | `LaunchedEffect(Unit) { AppEvents.dataChanged.collect { … } }`; post with `announceDataChanged()` |
| `Task { await … }` | `val scope = rememberCoroutineScope(); scope.launch { … }` |
| `.sheet(isPresented: $x) { S() }` | `if (x) AppSheet(onDismissRequest = { x = false }) { S() }` (`design/Sheet.kt`) |
| `.sheet(item: $item) { S($0) }` | `item?.let { AppSheet(onDismissRequest = { item = null }) { S(it) } }` |
| `@Environment(\.dismiss)` | `val dismiss = LocalDismiss.current` → `dismiss()` (closes the sheet, or pops a pushed page) |
| `.interactiveDismissDisabled(x)` | `InteractiveDismissDisabled(x)` inside the sheet |
| `.presentationDetents([...])` | `Modifier.sheetPresentation(setOf(PresentationDetent.large))` on the sheet's root |
| `NavigationLink(value: ProviderRoute.x(id)) { label }` | `val nav = LocalNavigator.current` … `Modifier.clickable { nav.push(ProviderRoute.x(id)) }` |
| `ProviderRoute`, `ProviderSection`, prefills | same (`app/Sections.kt`) |
| `@Environment(\.horizontalSizeClass)` | `LocalSizeClass.current == SizeClass.regular` |
| `@Environment(\.openURL)` | `val open = rememberOpenURL(); open("tel:…")` |
| `@Environment(\.colorScheme) == .dark` | `LocalIsDark.current` |
| `.alert` / `.confirmationDialog` | the iOS kit's own `ConfirmSheet` where the Swift uses it; a plain `.confirmationDialog` → `ConfirmSheet` too (the web never uses system dialogs) |
| `Menu { … } label: { … }` | `DropdownMenu` anchored to the label (`design/Menus.kt` once ported: `AppMenu`) |
| `ScrollView { VStack(spacing: 12) }` | `Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp))` |
| `List` / `LazyVStack` | `LazyColumn` |
| `HStack/VStack/ZStack(alignment:spacing:)` | `Row/Column/Box` with `Arrangement.spacedBy` / alignment |
| `.frame(maxWidth: .infinity, alignment: .leading)` | `Modifier.fillMaxWidth()` + alignment on the parent / `wrapContentWidth(Alignment.Start)` |
| `RoundedRectangle(cornerRadius: r, style: .continuous)` | `RoundedCornerShape(r)` |
| `Capsule()` | `RoundedCornerShape(50)` / `CircleShape` |
| `.strokeBorder(c, lineWidth: 1)` | `Modifier.border(1.dp, c, shape)` |
| `withAnimation(.spring)` / `.transition` | `animate*AsState` / `AnimatedVisibility` / `AnimatedContent` with similar timing |
| `UIPasteboard` | `LocalClipboardManager` |
| `ShareLink` / share sheet | `Intent.ACTION_SEND` (`design/ShareSheet.kt` once ported) |
| `PhotosPicker` / camera | `rememberLauncherForActivityResult(PickVisualMedia())` / `TakePicture()` |
| haptics | `LocalHapticFeedback.current` |

## Rules

- Port **everything** the Swift file has: every state (loading, empty, error, offline), every
  sheet, button, menu, confirmation, animation and accessibility label (`contentDescription`,
  `Modifier.semantics`). Read the Swift line by line. Keep the Swift comments that explain a rule
  (shortened is fine).
- Same layout numbers as iOS (paddings, sizes, radii, font sizes, colours).
- If you need a symbol another area owns and it is not built yet, add the **smallest stand-in**
  in `_stubs_<yourarea>.kt` placed in the **owner's package** (e.g.
  `modules/schedule/_stubs_home.kt` with `package com.pawmiaw.business.schedule`), with the
  exact Swift name and the Kotlin signature these rules give it, and a `// STUB: <Swift file>`
  line. The merge deletes every `_stubs_*` file, so never put real code there. List your stubs in
  your report.
- Don't edit files you don't own. Missing icon names: `Glyph` draws a dashed circle; list them in
  your report instead of editing `GlyphNames.kt`.
- No secrets, no keys, no real credentials anywhere.

## The bar of an opened page

A page opened from another says what it is in its own bar (the owner, 29 Dec 2026). `ModuleHeader` does it
by itself (`PageBarState.header`, drawn by `providerPage`): a page never draws its bar.

- **Phone** (and a folding one closed): no wordmark. Back, the real photo (else the icon on its pale
  colour, or initials), the name, one line, and the header's round buttons (`tool`, the fold's). The card
  under it starts with its chips and has no title row; with nothing else to say it isn't drawn. Folded,
  the card still shows its numbers and its actions.
- **Tablet, iPad and an open fold**: the card stays whole and the bar has the wordmark beside the back
  arrow (never an empty bar); the photo and the name take its place once the card is scrolled past.
- `barLine` is the bar's line where the subtitle is too long or says something else first (whose pet it
  is): keep it to one short fact or two. A sentence never goes in the bar. What the bar cuts (a long
  name) or leaves out is in the card.
- A page with no `ModuleHeader`, or one still loading, has its page title in the bar. A section's own page
  keeps the wordmark. In a
  sheet nothing changes.

## Status (2026-11-05)

Everything in the iOS business app (PawMiawBuisness-iOS 74221cd, plus that working tree's online-booking
reschedule asks) is ported: core, workspace, the whole design kit, the shell, sign-in, and all 13 modules.
No stand-ins (`_stubs_*.kt`) are left. Checked on the emulator against the local backend: every section
opens with its content (phone and tablet, English and Spanish, light and dark), pushed pages and the back
gesture, the booking sheet (steps, folding client picker, two-button footer), the discard question.

Known differences on purpose (platform): Google Maps first in map links; Material date/time pickers inside
the app's sheet; CameraX + ML Kit for barcodes; Canvas charts where iOS uses Swift Charts.

Plans and setup (iOS bed2c2a): a business that never paid shows whoever manages the plan the plans
(`onboarding/PlansScreen.kt`, list prices in `workspace/PlanCatalog.kt`); the paused screen's
"Choose a plan" and the read-only strip open them as a sheet. Bought on Google Play (below).
Once paid, setup's four steps run natively (`onboarding/Setup*.kt`) on the same `/provider-setup` endpoints
as the web. Not in it yet (as on iOS): closed days, several stay spaces, the Olfato card.

The Free plan (`free`: one person, one location, 1 GB, no card, no end date; paw-miaw-backend
lib/provider-free-plan.ts): `access.phase == "free"` is open with no banners; Subscription shows it
(`modules/money/BillingScreen.kt`). Refusals at the plan's edge (`seat_limit_reached`, the location
codes, `storage_limit_reached`, Olfato's `olfato_plan_required` / `olfato_plan_quota`) open one sheet,
`workspace/PlanLimitSheet.kt` (`PlanLimitCenter.show`, hosted on the root; uploads past the storage open it
from `API.data` itself). The owner of a paused business can "Continue on Free" (`app/FreePlanSheet.kt`).

Free first, 7 days, paid on Google Play (iOS 4d2697e; PawMiawIos `docs/plans.md`): "Open my business"
makes it on Free, setup ends on "… is ready" (`onboarding/ReadyPage.kt`: try Business for the free days, or
stay on Free). `workspace/PlanOffer.kt` is the server's answer (free days left, Home's card, files, stores
open); `workspace/PlanPurchase.kt` buys through RevenueCat, whose public key comes from the server (App User ID =
the organization's id), and the server reads the purchase (`store/sync`). The pages with the corgis are
`app/PlanPages.kt` (`PlanHeroPage`, `PlanTile`, `PlanDonePage`). A debug build pointed at the backend's lab
buys in a pretend store (`goog_pretend`); `PAWMIAW_DEBUG_PLAN_LIMIT=<refusal code>` opens a limit's sheet.

Team invitations sent to the account are joined from the app (`WorkspaceInvitations`, in
`auth/WorkspaceChooserView.kt`): with no business yet, in the chooser, and from the account menu.

What opens another business (`Workspace.load`, `choose`, `openJoinedBusiness`) runs in `Workspace`'s own
scope, as iOS's `Task { }`: it takes away the screen that asked, and with it that screen's
`rememberCoroutineScope()`. What the screen says afterwards goes in `Workspace.shared.launch { }`.

Unsaved changes (Availability, Settings): anything that changes section, location or business runs
inside `LocalLeaveTeamEditor.current { … }`, which asks first. The shell asks over any open sheet, so
iOS's `TeamLeaveInSheet` isn't needed here.

An optional value in a request body: Swift's `body["x"] = nil` leaves the key out, Kotlin's sends
`null`. Where the server takes a value or nothing (`locationId`), write `x?.let { body["x"] = it }`.

Amounts: `Money.read` is the web's one reader (`src/lib/money-input.ts`), tested with the web's own
cases. Text that can't be read ("45.000") gives no cents, shows its sentence, and stops whatever
saves: `ProviderModal` does it for its boxes; a page, or a sheet's own button, provides its own
`LocalUnreadableAmounts` and calls `stop()` (setup, the counter's discount, opening a register).

A visit's note (`SchedNoteDraft.kt`) is kept on the phone (`noBackupFilesDir`) until the server has
exactly that text. Its saves run in `SchedNoteDraft.saves`, not the page's scope, and only while
the person who wrote it is signed in; signing out clears the folder.

**A photo never takes a column of its own down the card** (the owner's rule, 30 Nov 2026). On a phone it
stands beside the name and one or two lines of details, and nothing else. Everything below (chips, notes,
facts, addresses, totals, buttons) starts at the card's left edge: never a `padding(start = 52.dp)` to line
it up with the name. The same goes for a person's photo, a product's picture and a round icon. A tablet
row may keep real columns.
- A row with a time or a date has it on its own line, with the state at the right, or under it when it
  doesn't fit (`RowTopLine`).
- Home's rows are `EdgeRow` and `EdgeRowBody`, which already do this.
- With nothing to say below, draw nothing: an empty `Row` or `FlowLayout` still takes a gap.
- In a line that wraps, a "·" is in the same text as what follows it, so no line ends in one.

Signed out (29 Nov 2026): `auth/SignInView.kt` (the steps and what they do), `auth/AuthViews.kt` (what
they are made of), `auth/SocialSignIn.kt` and `auth/AppleSignIn.kt`. Sign in, sign up, the six-digit code
and asking for a new password are in the app; the new password itself is chosen from the emailed link.
Every step has the same header and opens at the top of the page. `AuthModel` is a ViewModel, so a change
of language (which redraws every screen) keeps the step and what is typed; it is never saved to disk.
The password is one field, hidden with `PasswordVisualTransformation`: never swap fields, and never
another kind of transformation (Compose marks the field a password, and hides its words from what reads
the screen, only for that one).

A pet's history from a visit, a stay or the hospital (`PetHistoryButton`, and the pet's photo in the
visit's and hospital's header) is the chart only to read: `ProviderRoute.petHistory` →
`PetHistoryScreen`, which turns on `LocalChartReading` (iOS `chartReading`). Anything new on the chart
that writes or leads to another page asks it; only prescriptions and hospital stays open theirs.
`RouteView` turns it off for every page, so a chart opened any other way is the normal one. A consent
there has no PDF button, because the server may have to seal and store the PDF to send it. An incident
shows its details in place. The brief still asks for itself on opening, as on the normal chart.

Moving between days (30 Nov 2026), the same on Home, the Agenda (day and week), the hotel's board and
daily care, Domicilio, the free times of an online request and Finance's daily closeouts:
`design/DayGlide.kt` (iOS `DayGlide.swift`), its rules in `design/DayGlideRules.kt` (no screen in
them, tested).
- The day on screen fades to 40% in 160 ms while the next one is read, and the next one starts at that
  same 40%, 44 dp to its side (`DayGlideRules.start`, `target`): the page is never blank. Each new day has
  its own animation, made in the same composition. Don't multiply two fades: it would start at 16%.
- A day that is already here waits those 160 ms too (`waitForDayToLeave`: Home's today), and not if
  another is chosen meanwhile.
- Each page keeps two days: the one ASKED (the week changes it, outside the part that moves) and the one SHOWN, set with its data with nothing suspending in between. Until they are
  the same, the day on screen is faded and can't be touched.
- So every failure must end the wait. Home, the Agenda and Finance show the error as the day asked,
  with none of the last one's data; the hotel and Domicilio go back to the day shown, with a toast.
  Set "shown" from what was asked, never from the day the server names: if they differed, the page
  would stay faded.
- Which answer to take is `LatestAnswer`, keyed by all the reading depends on (day, person, place).
  Not "only the last one started": that one may be cancelled and never answer.
- What is outside the moving part must not act on the day leaving either: the Agenda's "New visit"
  uses the day asked, its next free time waits, and Domicilio's bottom bar moves with the list.
- With the phone's animations off (`ValueAnimator.areAnimatorsEnabled()`), nothing moves.

The week (the owner's rule, 30 Nov 2026), the same on every page that moves between days
(`design/WeekStrip.kt`, iOS `WeekStrip.swift`): **always in sight in its own card (`WeekCard`), except on
Home**, where the header's calendar button (`WeekButton`) shows and hides it, and it starts hidden. No
page has its own arrows, date pill or "Hoy". (A hospital stay's sheet, filters and form dates are
something else.)
- `WeekDays` is plain dates (no clock, no zone; tested). Weeks count from today, or end today where no day
  ahead can be opened (`endsToday`). `first` and `last` are the days that can be chosen; the month opens a
  calendar with the same limits.
- The arrows and the swipe turn the week and leave the chosen day alone, unless the page shows several
  days (`turnsDay`). `wholeWeek` marks the seven: the Agenda's week view, whose grid is exactly those days
  (`SchedAgendaRange`, tested; both count from the model's own `today`, also past midnight).
- `ShownWeek` (tested) is the week on show: another day chosen brings its own back, and so does midnight.
  It is worked out while drawing, not in an effect, or past midnight the week would slide.
- The swipe is taken only once it is more sideways than down (`WeekDays.sideways`), so the page still
  scrolls from there. Don't use `detectHorizontalDragGestures` here: it can take a vertical scroll.
- The dots are `DayMarks` (`GET /provider-day-marks`, the week and one on each side, tested), cleared for
  another business or location. A late reply is dropped; a failure or an older server only means no dots.
  `dots` is only what the page shows, also for TalkBack; with none, nothing is asked for. There are none on
  Domicilio, a request's free times, the day's care and the day closes.
- A day's counts are in its `contentDescription`, not `stateDescription`, which would replace "selected".
- On Home the week is inside the header that changes with the day. `DayGlideParts` moves nothing itself:
  only each `MovesWithDay { }` inside it fades, moves and stops taps. The header's `tool` and `drawer` are
  in none, so the week always answers. What it keeps is in `HomeWeekModel`, above both pages, and its two
  parts are `movableContentOf`, so they go from one header to the other as they are. That needs both headers
  in the same composition: Home measures the width once (`BoxWithConstraints`) and gives it to both.

The tablet's sidebar (30 Nov 2026) folds into a rail of icons, as on the iPad and the web: 256 or 72,
`app/SidebarRail.kt` (the choice and the rules, tested) and `SidebarShell` in `app/AppShell.kt`. The
phone's drawer is never a rail (`LocalSidebarRail`'s default).
- `SidebarChoice` keeps it in `AppContext.defaults` (`pawmiaw.negocios.sidebar.collapsed`, iOS's key).
- Only the sidebar's width animates (in layout, with its content measured at the width it is going to);
  the page stays in the same place in the composition. Don't put the two states in an `if` around the
  page, the search or the menus: what they have open would close.
- The page gets 184 dp more or less. A page that changes layout at a width must keep its parts:
  `HomeBoard` uses `movableContentOf` at 940.
- Ctrl+B is an unhandled-key listener on the window's view, so text fields, the keyboard app, sheets and
  menus come first, and it needs no focus (a Compose `onKeyEvent` would).
- A number sits beside its button, not in it: the press layer would cut it. Its text stops growing at 1.3×.
- The app has no tooltips, so a pointer or a long press doesn't show an icon's name.

Patient access (30 Nov 2026): whose history each person sees, as `docs/patient-access.md` in PawMiawIos
says. The server decides; the app only hides what it would refuse. Every new field may be missing (an
older server): then it is as before.
- **Settings › Patient history** (owner and admins): `modules/team/TeamPatientAccess.kt` (iOS's file). A
  404 hides the row and Home's card (`HomePatientAccessCard`). A save that fails puts the saved choice back.
- **One person:** in `TeamAccessSheet`, sent only when an owner or admin changed it (`null` = as the
  business). It and the role `care_staff` are offered only when `GET /provider-workspace-roles` lists the
  role. Use `TeamRole.choices(roles, current)`, not a fixed list.
- **The chart:** ask `ClientsChartAccess` (`ClientsModels.kt`, tested) before adding anything that writes or
  leaves it; seeing isn't changing. Each visit's `opens` and each record's `signs` come from the server:
  don't compare people's ids for them. A chart needs only `clients.view`. `ClientsAccessLogCard` is never on the
  history opened from a visit. "No allergies" without records is said only if the server sends them (`says`).
- **Other screens:** `workspace/PatientAccess.kt` (tested): `linksToClients` before a client's link, and
  `opensChart(taken)` before a visit's pet link. On the record page, `RecordsAccess.works` before an action.
- **A client who doesn't open (404):** the booking sheet and a new record use the visit's own names
  (`SchedClient.of`, `RecordsClient.named`). Don't make a visit's flow wait for `GET /provider-clients/{id}`.
- **The care role** (`Workspace.onlyOwnCare`) has no change history (`AuditHistoryCard` draws nothing) and
  isn't asked about families' requests. Use that check, not the role alone: an owner can add permissions.
- **"Add your first client and pet"** stands in for a page only through `Workspace.businessHasNoClients(count,
  narrowed)`, never a bare `== 0`: most people count only their own clients, and would lose their visits,
  patients and records behind it. `narrowed`: the request was for one person's (Records follows its filter).
- **Follow-ups made from a record** arrive without its title and note for who doesn't read the pet. Use
  `fromRecord` and `opensRecord`: they aren't "Added by hand", and the record doesn't open.
- **403 `patient_read_only`:** always show the server's sentence, before any general 403 text.

### Apple and Google

Each button has its own check (`SocialSignIn.appleReady`, `googleReady`). Until it passes, a release
build doesn't have that button, and a debug build shows it and says it isn't set up. The settings are
in `gradle.properties` (none is a secret; `-Pname=value` tries another). **Both are off, and real
sign-ins have not been tried.** What the owner has to do:

- **Apple** (off while `pawmiawAppleServicesId` is empty)
  1. Deploy the backend with `POST /api/auth/apple/business-android-callback`.
  2. In Apple Developer, add the Return URL
     `https://api.pawmiaw.com/api/auth/apple/business-android-callback` to the Services ID that is the
     backend's `APPLE_CLIENT_ID`. The family app's Return URL stays as it is.
  3. Put that Services ID in `pawmiawAppleServicesId`, build, and try it. Apple needs https: a debug
     build on the local backend stays off (`appleReady`).
- **Google** (off while `pawmiawGoogleAndroidClient` isn't `YES`)
  1. In the Google Cloud project of `pawmiawGoogleServerClientId` (the backend's web client, the one
     the iOS apps already name), create an Android OAuth client for `com.pawmiaw.business` for each
     SHA-1 that signs an app people run: Play App Signing, the upload key, and the debug key to try it
     here. The family app's clients don't count: they are for its own package.
  2. Check that the backend's `GOOGLE_CLIENT_ID` is that web client.
  3. Set `pawmiawGoogleAndroidClient=YES`, build, and try it. With a wrong SHA-1, Google can answer as
     if the person had cancelled, so nothing is said.

How Apple's answer is checked (`AppleAttempts`, tested in `AppleSignInTest`): the state and the nonce are
new for each attempt, only in memory, and work once; a link with another state changes nothing; the
token must name this attempt's nonce, and the server checks the token itself. Coming back without an
answer cancels without a message (`MainActivity.onPause`/`onResume`); so does waiting 10 minutes. If
Android stops the app meanwhile, the answer is ignored and the person starts again. `MainActivity` takes
the answer out of its intent and never keeps it. Any other `pawmiawnegocios` link is treated as before.
Google's has no nonce, as in the family app: the server doesn't compare it.

Known gaps to look at next:
- Email and password have no autofill: Compose 1.7 has no content types (iOS `.textContentType`).
- Cents are an `Int` (iOS: 64 bits), so amounts stop at 21,474,836.47. `Money.parse` refuses more.
- ⌘K opens search on iOS with a keyboard; not on Android.
- The soft keyboard's search key doesn't submit `SearchField` (no submit hook in the kit yet).
- `ChoiceCards` / `Segmented` don't dim inside `Disabled { }` (callers block the change instead).
