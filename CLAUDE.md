# deco.chat Android — agent playbook

Native Kotlin/Compose client for deco.chat, the sibling of decocms/chat-ios.
Room: https://chat.decocms.com/b/a6879c369533 (report progress there).

This file is the contract for working here unattended. Read it before touching code.

## How changes land (merge policy)

Gui, 2026-12-02. The same section is in decocms/chat, chat-ux, chat-desktop, chat-ios and chat-android. Only "In this
repo" changes from repo to repo. The goal: fast evolution with little review deadlock. Good tests let everyone on the
team ship; a senior review is kept for the parts that are expensive to get wrong.

Two tiers:

- **Surfaces**: decocms/chat-desktop, chat-ios, chat-android and chat-ux. A green PR may be merged by its author.
  Green = every CI check passes, and each finding of the PR's review in the deco.chat room decentralized code review
  (https://chat.decocms.com/b/27bb021889d1: a thread per PR, where a Reviewer agent reviews it with the deco-pr-review
  skill) is fixed or answered. Most reviews there come after the merge, so do not wait for one: fix forward when it
  comes. cubic is no longer used (Gui, Dec 27 2026).
  Everyone on the team is invited to open PRs here and ship them to production. No human
  approval is needed; ask for one when you want a second opinion.
- **Core**: decocms/chat, the whole repo: the web app, the Workers and the server, the CLI and the plugins, the data
  model (D1 and Durable Object schemas, migrations, stored formats), the protocols and APIs that the clients depend on
  (`/api`, `/ws`, `/realtime`, `/api/rpc`, `/mcp`, OAuth) and the architecture. A PR here also needs an approving review
  from one senior engineer before it merges: Gimenes (`tlgimenes`), Dex (`vibe-dex`), Tavano (`guitavano`), Guilherme
  (Gui, `vibegui`), Camudo or França (`pedrofrxncx`). The author is not the approver. In an incident (production
  broken, `main` red) a fix may merge on green, and a senior reviews it after the merge, in the same PR.

What makes green worth trusting:

1. Tests cover the change. New behavior gets a test that fails without it; a bug fix gets a test that reproduces the
   bug. A test that still passes with the feature removed does not count. Use the repo's end-to-end tools too ("In this
   repo").
2. CI runs on every PR. Never merge red. Never skip, weaken or turn off a check to get green.
3. `main` is always shippable: a merge to `main` is a release, or goes out with the next one. If `main` breaks, fix
   forward at once before other work ("After your PR merges").
4. Risky, large or half-done work goes in behind a feature flag, off by default, so it merges early and in small PRs.
   Remove the flag when the feature is done.
5. Small PRs: one feature or one epic per PR.

After your PR merges (Gimenes, 2026-12-18). PR CI is fast (lint, compile, quick checks); the long e2e, device and
loopback tests run only on `main`, so `main` is where a change is verified:

- Watch `main`'s CI run for your merge commit until it completes (`gh run list --branch main --commit <sha>`, then
  `gh run watch <id>`). Each merge commit gets its own run on `main`; only PR runs cancel each other.
- If `main` goes red, open a follow-up fix PR at once: fix forward; revert only when a fix is not quick. Link the PR
  that broke `main` in the fix PR, and say so in the deco.chat thread.
- Never leave `main` red, and merge nothing on a red `main` except the fix.

Across repos:

- A surface change that needs a core change waits: the core PR merges and deploys first, then the surface PR.
- Core keeps protocols backward compatible: add fields and routes; do not change or remove what a released client
  reads until no supported client reads it (write the compatibility window in the PR). So each surface ships on its own.
- When what a person sees changes, update decocms/chat-ux (status, `where`, CHANGELOG) in the same delivery.
  Open that chat-ux PR with this one (steps: `skills/chat-ux-sync/SKILL.md` in decocms/chat-ux) and link it in this
  PR's body, or write a line `chat-ux: n/a — <reason>`: the `chat-ux sync` check (`.github/chat-ux-sync/`) fails a
  feature PR without one. Flip the status to `ok` when this PR merges.

In this repo:

- Tier: surface. Merge your own PR when it is green.
- Green: `CI` (`assembleDebug`, lint) and, when the build changes, `Release` (signed build and, on the PR, smoke test on
  an emulator). Every merge to `main` publishes `android-latest` ("Releasing").
- Flags: no build flags (Android Auto, and with it `decoCarApp`, was removed for the Play production review;
  README › Android Auto). For a per-person flag, read the server's `flags` from `/api/me` (decocms/chat `src/flags.ts`;
  adding a flag there is a core change).
- Local signoff (`gh ci-ok`, [decocms/gh-ci-ok](https://github.com/decocms/gh-ci-ok)): the `ci-ok` commit status is
  green when either Actions or your machine ran the checks. Push, then `gh ci-ok` runs `.github/ci-ok.yml` (the same
  `./gradlew assembleDebug testDebugUnitTest lintDebug` as `CI`). It refuses a dirty tree or an unpushed HEAD, cancels
  the `CI` runs for the commit at start, and posts `ci-ok` = success or failure at the end (`gh ci-ok rerun` hands a
  failed commit back to Actions). In `ci.yml`, the `gate` job skips `build` when `ci-ok` is already success or a local
  run is alive, and the `ci-ok-post` job posts success when `build` passed. `Release` (the smoke test) is not part of it and
  still runs. `ci-ok` is the check that branch protection will require. Trust: anyone with write access can post a
  status; the description says who signed off.
- Gaps: no UI or instrumented tests in CI (only the build, lint and the release smoke test); the repo is private
  on the free plan, so `main` can have no branch protection.

## The loop

You can see this app. Use that.

```bash
make build       # ./gradlew assembleDebug
make lint        # Android lint
make run         # install on the running emulator/device and relaunch
make screenshot  # artifacts/screen.png — then Read that file
make loop        # run + screenshot in one step
```

After any UI change: `make loop`, then **Read `artifacts/screen.png`** and judge it.
A change you have not looked at is not finished.

## Rules that keep the loop working

1. **Versions live in `gradle/libs.versions.toml`.** No version strings in build files.
2. **Every interactive or assertable view gets a `Modifier.testTag`, declared as a
   constant in `core/A11y.kt`.** Keep the names aligned with chat-ios
   `App/Core/A11y.swift`. `testTagsAsResourceId` is on, so UiAutomator and adb
   address views by those tags. Coordinate taps are flaky.
3. **`make run` force-stops the old process first.** Launching over a running app
   shows stale UI.
4. **One emulator.** Don't boot others; `ANDROID_SERIAL` picks a device when several are attached.
   Boot it without a window (`emulator -avd <name> -no-window -no-audio`): this is somebody's Mac, and `make screenshot`
   works the same. Whoever booted it shuts it down when done (`adb -s emulator-XXXX emu kill`); leave alone one that was
   already running.
5. **Mirror chat-ios.** A feature in `App/Features/X` lands in `features/x`; a core
   type in `App/Core/...` lands in `core/...`. Read the Swift first: it holds the
   server quirks already paid for.
6. **No fake business logic.** A screen without data shows a placeholder, not
   invented rows. Sample data, when it comes, is behind a debug flag like iOS's
   `DECO_SAMPLE_DATA=1`.

## Verification before you call something done

- `make build` clean and `make lint` green (CI runs both).
- A test that would still pass with the feature removed is worse than none; break
  it on purpose once to confirm it bites.
- `make loop` + read the screenshot.

## Releasing

Every merge to main runs `.github/workflows/release.yml`: signed release APK + AAB
(signature and R8 JNI checks; the emulator smoke test, `scripts/smoke-release.sh`, runs only
on PRs that touch the build, R8 rules or `release.yml`), published as prerelease
`android-<versionName>-<run>` and as the rolling `android-latest`:
https://github.com/decocms/chat-android/releases/download/android-latest/deco-chat-android.apk
(private repo: GitHub login needed). Release `versionCode` = commit count of HEAD;
debug stays at 1. The upload key lives outside the repo (`~/.android-keys/`, its README
has the passwords; CI has it as `ANDROID_KEYSTORE_*` secrets). `make release` /
`make smoke` locally (debug-signed without the key). A release APK and a debug APK
have different signatures: never install one over the other on Dex's phone (it would
need an uninstall, which signs him out).

Google Play (README › Releasing): after the GitHub release, the `play` job of release.yml
runs `scripts/play.mjs publish`: the AAB + `mapping.txt` uploaded once, its versionCode put on
every track of repo variable `PLAY_TRACKS` (`internal,alpha`; empty = `PLAY_TRACK`) in one
edit, status `PLAY_RELEASE_STATUS`. Only on pushes to main (a `v*` tag has the same
versionCode as its main build). A re-run does not upload again a versionCode Play has.
Skipped with a notice without secret `PLAY_SERVICE_ACCOUNT_JSON` (key of
`play-publisher@deco-chat-android.iam.gserviceaccount.com`, no GCP roles; its Play
permissions are granted in Play Console). A Play failure turns only that job red.
Production is `.github/workflows/promote.yml` (workflow_dispatch: `from` main | tag |
versionCode, `to`, `rollout`, `action` promote/halt/resume/complete, `release_notes`,
`dry_run`): it assigns an existing versionCode to a track, never uploads. Never commit a
production release without the go from Dex in the room; `dry_run=true` is always fine.
The first AAB of the app must be uploaded by hand in Play Console (API limitation).

### Crash reports (Crashlytics)

Firebase Crashlytics, project `deco-chat-android`, app `1:94808009056:android:c379911b83c0e698511605`:
Kotlin crashes, ANRs and native crashes (`firebase-crashlytics-ndk`: WebRTC, ML Kit). Crash logs and
device info only; no Firebase Analytics (none compiled in, and the manifest deactivates it). Like FCM,
it is on only in a build with `app/google-services.json`. On in release builds (Play, `android-latest`);
off in debug builds, so an agent's emulator crash does not land among the testers'.

- **Deobfuscation:** the Crashlytics Gradle plugin uploads each release build's R8 `mapping.txt`
  (task `uploadCrashlyticsMappingFileRelease`, part of `assembleRelease`), authenticated by the API key
  in `google-services.json`: no service account, nothing to set up in CI. By hand, for a build already out (its `mapping.txt` is on its GitHub release; the id
  is the `com.google.firebase.crashlytics.mapping_file_id` string in its APK):
  `npx firebase-tools@latest crashlytics:mappingfile:upload mapping.txt --app <app id> --resource-file <values xml with that id>`.
  Native frames are not symbolicated (WebRTC and ML Kit ship stripped `.so` files): they show the
  library and offset.
- **Reading crashes (agents):** the read commands sit behind a firebase-tools (15.x) experiment:
  `FIREBASE_CLI_EXPERIMENTS=crashlyticscli npx -y firebase-tools@latest crashlytics:reports:get topIssues --app <app id> --project deco-chat-android`,
  then `crashlytics:issues:get <issueId>`, `crashlytics:events:list` / `crashlytics:events:get <event>`
  (same env var and flags; the 10.x CLI on this laptop has none of them). Same data over REST:
  `https://firebasecrashlytics.googleapis.com/v1alpha/projects/94808009056/apps/<app id>/reports/topIssues`
  and `/events?filter.issue.id=<id>`, with the Firebase CLI's OAuth token.
- **Test crash (debug builds only):** `adb -s emulator-XXXX shell am broadcast -n cx.deco.android/.debug.CrashTestReceiver`
  (add `--es kind native` for a SIGABRT). It turns this install's reports on and crashes; open the app
  again and the report is sent. It shows in Crashlytics under versionCode 1 (`…-debug`) within minutes.

## Writing

- User-visible text in Portuguese first (`res/values`) and English (`res/values-en`).
- Every delivery updates decocms/chat-ux `data/requirements.json` (`status.android`,
  `where.android`) and its CHANGELOG, in the same change.
- One PR per epic.

## Backend

deco.chat (`chat.decocms.com`, decocms/chat). Sign in as the person: OAuth with
scope `person offline_access`, dynamic registration + PKCE + loopback redirect on
127.0.0.1 (the server refuses custom schemes). The HTTP client must hold no
cookies. Details and the traps in `core/chat/ChatOAuth.kt` and chat-ios
`App/Core/Chat/ChatOAuth.swift`. The Bearer works on `/api/*`, `/ws/<room>`,
`/ws-me`, `/auth/room`, `/auth/profile`; never on `/mcp`.

Room socket: JSON-RPC 2.0, `state` first then events; commands with an id get an
answer. Protocol: decocms/chat-desktop `docs/socket.md`; reference client:
chat-ios `App/Core/Chat/RoomSocket.swift`.

Server gaps (same as iOS): no native push (Web Push only — Android needs FCM
support server-side), no app links (needs `assetlinks.json`). Until push exists,
features/notifications chimes while the app is on screen and looks at /api/me +
/api/inbox every 15 minutes (WorkManager) while it is closed. FCM turns on
when `app/google-services.json` exists (BuildConfig.FCM) and the server takes
the token (`POST /api/push/fcm/subscribe`; 404 = not yet).
The file (Firebase project `deco-chat-android`) is gitignored: CI and Release
write it from the repo secret `GOOGLE_SERVICES_JSON` (base64); locally, get it with
`firebase apps:sdkconfig ANDROID --project deco-chat-android -o app/google-services.json`.

## Where things live

```
core/                      no UI; JVM-testable
  A11y.kt                  every test tag (mirror chat-ios A11y.swift)
  AppContainer.kt          what features may ask for; LocalAppContainer
  AppForeground.kt         StateFlow<Boolean>: sockets live only while visible
  LocalCache.kt            last good copy for instant draw (cleared on sign-out)
  auth/                    AuthModel, TokenStore, Pkce (sign-in)
  chat/
    ChatModels.kt          wire shapes (shared/schemas.ts, shared/room.ts), ChatJson
    ChatApi.kt             REST /api/*, /auth/room, /auth/profile
    RoomEvent.kt           JSON-RPC frame → event (shared/events.ts)
    RoomSocket.kt          one WebSocket: Bearer, backoff 1→30 s, rc, ping, commands with answers
    RoomState.kt           a room's state folded from its events (pure)
    RoomSession.kt         ChatRealtime (socket factory) + RoomSession (socket + state + commands)
    MeRepository.kt        /api/me live over /ws-me, cached
    RoomCache.kt           rooms opened on this device (room-<id>.json, 7 days); the socket resumes
                           from them (since/at/eh/rev): `container.rooms`, saved by RoomModel;
                           the spec is decocms/chat docs/replica.md (PrivateAsks = its Invariant 4)
  ui/                      shared UI kit — use it, don't rebuild it
    Faces.kt               Avatar (photo/initial/agent ✻, online dot), RoomIcon, Tint, avatarColor
    States.kt              LoadingState, EmptyState, ErrorState(retry)
    RelativeTime.kt        listTime ("14:05"/"Ontem"/weekday/dd/MM/yy), clock, day, relative ("há 5 min")
    Images.kt              Coil ImageLoader over the Bearer client, ChatImages URLs, LocalChatOrigin
    Tokens.kt              the one size scale (web): Spacing, Radius, IconSize, AvatarSize by place, ControlSize
                           (icon button/chip/button/field heights), BadgeSize — use them, not bare N.dp; a missing
                           size is a new token. Text = theme typography
    Badges.kt              DecoBadge (a count or "@": circle at 1 char, full pill above; trimmed text) + DecoDot —
                           never hand-roll a badge from Text + CircleShape (a Text's 24 sp line makes it oval)
navigation/DecoNavHost.kt  routes: Login, Home, Archived, Company, Room(roomId, threadId?, messageId?), Settings, Profile(who?)
features/home/             Home (rooms list, chips, search, room menu, sheets), InboxList ("Esperando você" chip),
                           Archived/Company screens, onboarding; RoomCommands = one command on a closed room;
                           RoomDelete = "Apagar sala" (owner only, not DMs/groups; DELETE /api/books/:id, decocms/chat#1147)
                           ListPills (pure filter + the pills row, web list-pills) = version B top bar (decocms/chat#1564):
                           search always open + "+", pills Pra você · DMs · Não lidas · Esperando você · Abertas (phone
                           Threads: no DMs); a room: room/RoomListTop.kt (search, + Nova thread, Pra você · Todas ·
                           Não lidas · Fixados wide). Every list newest first, no sort
                           InboxBrief* = chat's summary of the day in the smart Inbox (decocms/chat#1355): the card's
                           `inbox_brief` state (core/chat/InboxBrief.kt) drawn by MessageRow, Concluir/Adiar with 5 s of
                           Desfazer, Lembrar after a confirm; "Triar agora" = TriageFocus (inbox.triage-focus, decocms/chat
                           #1618/#1643/#1648): a full-screen focus over the Inbox, the item follows the finger, the thread
                           drawn by the room's own MessageRow from POST /api/smart-inbox/triage(/thread), E/S/M/R sent at
                           once (back on an item, another action). It is a continuous queue (decocms/chat#1763): the
                           summary is rebuilt while it is open (POST /api/smart-inbox/brief) and InboxBriefModel.merge puts
                           what came back next; BriefUndo = the 5 s Desfazer; "Feito hoje" in inbox-brief.json (BriefStore);
                           debug `--es brief summary|triage|queue|answered|undo|triageundo|undofail|dismissedlist|end|…`
                           ShellHome = the phone home (web #1484/#1485): only the search on top, the floating + (HomeFab,
                           the rail's + menu), "Você" last on the bar (PhoneTabsBar → Settings); HomeNotices = invites,
                           requests and company rooms as one-line cards, 2 at most ("Ver todos", "Salas da empresa")
features/room/             RoomScreen (adaptive shell, top bar, status pill), RoomPane + RoomPanes
                           (the pane registry), ThreadsList (tablet sidebar; on a phone the foot bar's Threads opens it
                           in a sheet), PeoplePane, RoomSearchPane, ThreadCard; hosts ChatPane via LocalRoomSession.
                           A phone room's main chat and threads (deco.chat msgs 3266, 3268, 3272, 3279, 3283, 3325,
                           3327, 3328, 5130, 5160; not your Inbox's main, DMs, groups): the foot bar is five direct
                           actions, Doc · Threads · Chat · Apps · Arquivos (ThreadBar); the top bar ← title · Busca · ⋮
                           (ThreadMenu, in sections as web #1584: Thread/Sala: link, Status, Renomear, Deletar |
                           Chamada: Iniciar chamada, Call sem gravar | Equipe, Lembretes | the rest; rows ≥ 44)
features/chat/             ChatPane (reads LocalRoomSession) + ChatModel (composer state, commands; JVM-tested
                           with a FakeRoom), Timeline (grouping, days, folds), MessageRow, Markdown/MarkdownText
                           (blocks, inline spans, chips, mentions), Interactive + CardSpec (choices, polls,
                           cards, charts, embeds), Composer + Extras (mentions, attachments, emoji,
                           dictation, polls, selection), Forward, Files (previews, audio; a tap opens features/files)
features/agents/           AgentsPane (✻: state, switches, queue, Adicionar agent, setup) and
                           SandboxesPane (Agents na nuvem, terminal); pure rules in Agents/Sandboxes
features/docs/             DocPane (doc: parts, Markdown, mermaid/app web views, cards, versions, edit),
                           TasksPane (+ TaskList, also drawn in a thread's doc), DecisionsPane,
                           RemindersPane; DocsModel + DocCommands (the room commands they send)
                           CanvasPane (chat.doc-canvas: the doc's canvas, a tab after Doc; the web's editor as
                           assets/canvas-editor.js, rebuilt by tools/canvas-editor/build.sh from a decocms/chat checkout,
                           + assets/canvas-host.js = the app's socket; an agent's open_canvas = room event openDoc pane canvas)
features/files/            FilesPane (tabs, folders, versions, Nesta thread, upload), FileViewer
                           (full screen: zoom/swipe images, PDF, HTML, Markdown, CSV, audio),
                           RoomUploads (Uri → room file: the composer's attachments use it), FileCache
features/pins/             PinsPane (open by kind, Fixar um link, Desafixar), LiveFrame, PinTarget
features/apps/             AppsPane (room apps + MCP connections, connect, sign-in, remove),
                           AppHost (MCP Apps JSON-RPC + consent), AppFrame/AppWebView (the bridge)
features/call/             The room's call on the Cloudflare Realtime SFU (web/features/call): CallApi (/call/*
                           routes), CallSession (negotiation, pure; tested with a fake SFU + FakeMedia), WebRtcMedia
                           (org.webrtc) + BlurProcessor (ML Kit), CallHub (the app's live call, ?call=1 socket, ring),
                           CallService (foreground service), CallAudio (route), CallPane (the phone; opening joins),
                           CallStage, CallChrome (Na call strip + ring card around the NavHost)
features/account/          SettingsScreen, ProfileScreen
features/notifications/    DeviceAlerts (context.deco.alerts: chime on /ws-me alert, 15-min WorkManager look
                           while closed, sign-out cleanup), AlertPrefs (Notificações/Som switches), Chime
                           (the web's two-note tone), Notices (what's new → notifications, pure),
                           SystemNotifications (channel, permission, post) + NotificationLinks (tap → Room
                           route via DecoNavHost), DeviceAlertRows (Configurações › Este aparelho),
                           FcmPush + DecoMessagingService (FCM, only with app/google-services.json);
                           AppBadge (notifications.app-icon: Σ /api/me counts as a silent notification's number);
                           no Android Auto (removed for the Play production review, with features/car; README › Android Auto);
                           Conversation notifications: a message/mention/ask push is a MessagingStyle
                           conversation per room:thread (Conversations: key, Speech, ConversationStore on disk;
                           ConversationNotifications + a long-lived shortcut per room), voice reply and mark-as-read
                           through CarActionReceiver → CarReplyWorker/CarReadWorker (work with the app lock on);
                           a push tagged per conversation (`vb-<room>-<thread>`: it just turned unread) starts it
                           over; a swipe (delete intent) or `/api/me` counts without it (read elsewhere) forget it;
                           debug: `adb shell am broadcast -n cx.deco.android/.debug.FakePushReceiver --es title …`
designsystem/              DecoTheme (web colours; the Material surface/container/secondary roles mapped to them, no M3 purple; DecoTypography,
                           the web phone's type scale; decoDark() = the app's light/dark, not the system's), DecoTopBar, Placeholder
                           Motion (the one motion scale: push/pop, sideIn/Out, reveal; use it, not ad-hoc tweens),
                           DecoSheet (a bottom sheet whose content calls close(then) so it slides away)
```

Adding a feature: its entry composable in `features/<x>/` takes navigation as
callbacks and reads data from `LocalAppContainer.current` (pass what it needs to
its `ViewModel`, created with `viewModel { … }`). Add its route to
`DecoNavHost.kt`, its tags to `A11y.kt`, its strings to both `values` files.
Images: a bare `AsyncImage(ChatImages.file(origin, room, id))` carries the
Bearer (Coil's singleton loader is `container.imageLoader`); the origin is
`LocalChatOrigin.current`. Live data: `container.me.state` (rooms, waits), `container.roomSession(id,
thread, viewModelScope)` then `start(container.foreground)` / `stop()` in
`onCleared`. Nothing is appended locally on send: the `msg` event brings it.

## Room panes (features/room/RoomPane.kt)

The room screen owns one `RoomSession` and provides it as `LocalRoomSession`
(core/AppContainer.kt). `features/chat/ChatPane(roomId, threadId, modifier)`
and every pane read it; never open a second socket for the same room.

A pane is an `object` extending `RoomPane(id, @StringRes title, @DrawableRes
icon, slot)` in its own feature package, listed once in `RoomPanes.all`:

```kotlin
object FilesPane : RoomPane("files", R.string.pane_files, R.drawable.ic_room_files /*, PaneSlot.More */) {
    override fun available(state: RoomState, isDm: Boolean) = true      // optional
    override fun badge(state: RoomState, thread: String): String? = null // optional ("2/4" by the icon)
    @Composable override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val state by room.session.state.collectAsStateWithLifecycle()
        // room.session.command(...) / room.api / room.openThread(t, msgId) / room.openRoom(id)
        // room.openPane("tasks") / room.close() / room.notify("…") / room.isDm / room.roomId
    }
    @Composable override fun Actions(room: RoomPaneScope) { /* optional header buttons */ }
}
```

- `PaneSlot.Bar` = a button in sight (Doc, Pessoas, Busca); `PaneSlot.More`
  (default) = an item of ⋮, in list order.
- The shell does the rest: bar button (`A11y.Pane.open(id)`), the content's tag
  (`A11y.Pane.view(id)`), phone = pane replaces the chat with ← back; wider =
  pane beside the chat with its own header and ×; the same button closes it.
- Wave-2 panes are already listed as `SoonPane("files", …)` placeholders:
  replace your line with your object, nothing else in features/room changes.
- Per-pane state: `viewModel(key = "<id>/${room.roomId}") { … }` inside `Content`.
- Strings: put yours in your own `res/values*/strings_<feature>.xml`
  (room's are in `strings_room.xml`) so tracks don't collide on `strings.xml`.

## Current state

Sign-in (`core/auth/AuthModel.kt`, `core/chat/{ChatOAuth,LoopbackListener,ChatHttp}.kt`).
Data layer done and tested (`core/chat/*`, MockWebServer, real WebSocket
upgrades). Home and the inbox are live from `container.me.state`, Settings signs out; the room shell (top bar,
threads, panes, Pessoas, Busca) is done, Agents and Agents na nuvem are live (features/agents), so are
Doc, Tarefas, Decisões and Lembretes (features/docs) and Arquivos, Fixados and Apps (features/files, pins, apps): no `SoonPane` left. The chat
(`features/chat`) is done: timeline, rich text, long-press actions, interactive messages,
composer extras and forwarding (see below). There is no debug login skip: to reach Home, sign in
for real. Server: `BuildConfig.CHAT_ORIGIN` (`-PdecoChatOrigin=...`, default
https://chat.decocms.com).

Chat notes:
- Nothing is appended on send; the `msg` event brings it. An unanswered send keeps the
  draft and offers "Enviar de novo" with the same `client_id`; the `msg` with that
  `client_id` settles it (ChatModel.settle).
- `RoomSession.focus` = a message to scroll to and light up (the route's `messageId`,
  in-room `#m<id>` links); the chat clears it once shown.
- Links leave the room through `LocalChatNavigator` (provided around RoomScreen in
  DecoNavHost); faces open D's `PersonCardSheet`.
- Strings live in `strings_chat.xml`, icons are `ic_chat_*`.
- Warnings (decocms/chat-ux guia-texto-de-erro and `areas/ds/aviso.md`, the same on web, desktop and iOS): a failure
  happens where its action came from. Origin still on screen: an inline line (`core/ui/States.kt` `FailureLine`; a
  send's "Não enviada · Tentar de novo · Apagar"; a card's or a permission's answer "Não enviada · Tentar de novo" under
  its buttons, "Enviando…" meanwhile). No place on screen: the room's snackbar, the DS's own (`designsystem/Aviso.kt`
  `DecoSnackbar`, never Material's `Snackbar` nor a system `Toast`), 16 above the composer: `features/chat/Warnings.kt`
  `Warning` = time and button, `WarningHost` = one at a time, `LocalWarnings`. Every failure names its action ("Não deu
  para <ação>."): `Warnings.text(e, R.string.<action>)` / `WarningHost.failed(e, action, retry)`; 8 s with "Tentar de
  novo", a known refusal its own sentence without the button, 429 "Muitas tentativas. Aguarde um pouco." 4 s. Never
  show `e.message` or the server's words: the reason goes to `Warnings.log`. The connection is the status chip
  (`StatusChip`, 8 above the composer): "Reconectando…" after 2 s, "Sem conexão · Tentar de novo" at 15 s (at once
  when the device is offline), "Conectado" 2 s only after "Sem conexão"; outside a room `OfflineFrame` shows the chip.
  Nothing red under the composer: a limit is a 4 s snackbar.
  Strings in `strings_warnings.xml`; a new warning goes in the guide's table first.

Socket notes (beyond chat-desktop `docs/socket.md`):
- `connected` is true from the handshake: `/ws-me` may send nothing for a while.
- A command with no answer in 10 s throws `SocketException.Unconfirmed`: it may
  have landed. Resend with the same `client_id` (the room answers with the first).
- 403/404 at the upgrade is final (`RoomEvent.AccessLost`), no retry.
- A reconnect's `state` is the newest page: `RoomState` keeps older pages and
  never forgets that a thread was paged to its start.

Sign-in traps found on Android (besides the iOS ones):
- The Custom Tab runs in the app's task, so bringing MainActivity back after the
  loopback callback is allowed (BAL_ALLOW_FOREGROUND). From another task (plain
  Chrome) Android 15+ blocks it, hence the page's "Voltar ao app" link
  (`cx.deco.android://signed-in`, carries no data).
- Android 15+ cuts a background app's network ~5 s after it leaves the screen
  (`dumpsys netpolicy`: `<uid>-background-default`), and the callback arrives while
  the browser is in front: the code exchange waits for the app to be in front and for
  the network to be unblocked, then retries network errors with backoff
  (`core/auth/ExchangeGate.kt`, `AndroidExchangeGate`). Sent at once, it failed with
  "Can't reach deco.chat" ~20 ms before the firewall let the app through.
- Android freezes an app that waits behind the browser: about 60 s as the previous app,
  then cached, then frozen ~10 s later (`dumpsys activity processes`: `isFrozen=true`).
  A frozen 127.0.0.1 listener never answers, and the page after "Permitir" loads until
  "127.0.0.1 took too long to respond". `core/auth/SignInKeepAlive` (a `shortService`
  foreground service, started in `Browser.open`, stopped in `Browser.finished`) keeps
  the process out of the cached state for the sign-in; Android 14+ caps a short
  service at ~3 min (below 14 it is an untyped foreground service, no cap).
- The server ignores the port of a loopback redirect when matching, so the client
  id is cached per origin; a sign-in that does not complete forgets it.
- Closing the tab is detected in `MainActivity.onResume` (listener still waiting
  after a short grace).

MCP apps (features/apps): the app's HTML runs in a WebView with no base URL
(opaque origin). `AppHost.withShim` puts a script first that turns the page's
`window.parent.postMessage` (a top-level page is its own parent) into
`decoHost.post(json)`; answers go back with `window.__decoDeliver(json)`, a
`message` event from the page's own window, as from a parent frame. A
connection's sign-in (`/api/books/:id/connections/:cid/signin`) is a browser
redirect that needs to know who you are: the app asks it with the Bearer (no
redirect following), opens the `Location` in a WebView, and finishes
`/api/mcp-oauth/callback` itself with the Bearer instead of loading it.

Call notes (features/call):
- Never place a call in a real room to test: it rings people (a DM) and posts the call's
  line. CallSessionTest drives the whole negotiation against a fake SFU.
- Opening the call pane is the click that joins (once per opening; a rotation does not join
  again). The call outlives the room screen: CallHub owns it, its `?call=1` socket keeps the
  person in the call, CallService keeps the process; hanging up closes the pane.
- Screen share: the service takes the mediaProjection type synchronously
  (`CallService.projecting`) before the capture starts; Android refuses it otherwise.
