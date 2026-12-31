package cx.deco.android.core

/**
 * Every interactive or assertable view gets a test tag declared here, never an
 * inline string. Mirrors chat-ios `App/Core/A11y.swift`; keep the names aligned
 * so UI tests on both platforms read the same.
 */
object A11y {
    object Auth {
        const val TITLE = "auth.title"
        const val SIGN_IN = "auth.signIn"
        const val ERROR = "auth.error"
    }

    /** "O que há de novo" (home.update-notes; iOS `A11y.WhatsNew`, decocms/chat-ios#270). */
    object WhatsNew {
        const val SHEET = "whatsNew.sheet"
        const val LIST = "whatsNew.list"
        const val CLOSE = "whatsNew.close"
        const val EMPTY = "whatsNew.empty"
        const val FAILED = "whatsNew.failed"
        /** "Fechar", at the foot. */
        const val DONE = "whatsNew.done"
    }

    object Home {
        const val ROOT = "home.root"
        const val SETTINGS = "home.settings"
        const val ACCOUNT = "home.account"
        const val LOADING = "home.loading"
        const val ERROR = "home.error"
        const val SIGN_OUT = "home.signOut"
        const val LIST = "home.list"
        const val EMPTY = "home.empty"
        const val SEARCH = "home.search"
        const val PLUS = "home.plus"
        const val GUIDE = "home.guide"
        /** "Novidades" in the guide's menu: opens "O que há de novo" (home.update-notes). */
        const val WHATS_NEW = "home.whatsNew"
        const val NEW_ROOM = "home.newRoom"
        const val NEW_ROOM_TEXT = "home.newRoomText"
        const val NEW_ROOM_CREATE = "home.newRoomCreate"
        const val NEW_MESSAGE = "home.newMessage"
        /** "Novo comunicado" on the +, and its sheet (web broadcasts/BroadcastComposer). */
        const val NEW_BROADCAST = "home.newBroadcast"
        /** "Comunicado para a sala" in a room's menu. */
        const val ROOM_BROADCAST = "home.roomBroadcast"
        const val BROADCAST = "home.broadcast"
        const val BROADCAST_SEARCH = "home.broadcast.search"
        const val BROADCAST_CHIPS = "home.broadcast.chips"
        const val BROADCAST_COUNT = "home.broadcast.count"
        const val BROADCAST_EXCLUDED = "home.broadcast.excluded"
        const val BROADCAST_NEXT = "home.broadcast.next"
        const val BROADCAST_TITLE = "home.broadcast.title"
        const val BROADCAST_BODY = "home.broadcast.body"
        const val BROADCAST_MODE = "home.broadcast.mode"
        const val BROADCAST_DUE = "home.broadcast.due"
        const val BROADCAST_SEND = "home.broadcast.send"
        const val BROADCAST_UNDO = "home.broadcast.undo"
        fun broadcastAdd(email: String) = "home.broadcast.add.$email"
        const val NEW_MESSAGE_SEARCH = "home.newMessageSearch"
        const val WRITE_TO = "home.writeTo"
        const val REQUEST_SENT = "home.requestSent"
        const val ARCHIVED = "home.archived"
        const val ARCHIVED_LIST = "home.archivedList"
        const val COMPANY = "home.company"
        const val COMPANY_LIST = "home.companyList"
        const val MARK_READ = "home.markRead"
        /** A read room's "Marcar como não lida" (its main unread for you again). */
        const val MARK_UNREAD = "home.markUnread"
        const val COPY_LINK = "home.copyLink"
        const val EDIT = "home.edit"
        const val EDIT_TITLE = "home.editTitle"
        const val EDIT_SAVE = "home.editSave"
        const val ARCHIVE = "home.archive"
        const val CONFIRM_ARCHIVE = "home.confirmArchive"
        const val LEAVE = "home.leave"
        const val CONFIRM_LEAVE = "home.confirmLeave"
        /** "Apagar sala" (owner only), its confirm and the line when the server refuses (chat-ios A11y.Home). */
        const val DELETE = "home.delete"
        const val CONFIRM_DELETE = "home.confirmDelete"
        const val DELETE_ERROR = "home.deleteError"
        /** No rooms yet: "Criar sua primeira sala" under "Nada espera você." (chat-ios A11y.Home.firstRoom). */
        const val FIRST_ROOM = "home.firstRoom"
        const val CENTER_COUNT = "home.centerCount"
        /** The phone home (web #1484): the sticky search on top, the floating + and the notices' rows. */
        const val TOP_SEARCH = "home.topSearch"
        const val FAB = "home.fab"
        const val NOTICES = "home.notices"
        const val NOTICES_ALL = "home.noticesAll"
        const val COMPANY_ROW = "home.companyRow"
        fun inviteJoin(roomId: String) = "home.inviteJoin.$roomId"
        fun inviteDecline(roomId: String) = "home.inviteDecline.$roomId"
        fun companyCard(roomId: String) = "home.companyCard.$roomId"
        fun row(roomId: String) = "home.row.$roomId"
        fun unread(roomId: String) = "home.unread.$roomId"
        fun preview(roomId: String) = "home.preview.$roomId"
        fun waits(roomId: String) = "home.waits.$roomId"
        fun busy(roomId: String) = "home.busy.$roomId"
        fun online(roomId: String) = "home.online.$roomId"
        fun offline(roomId: String) = "home.offline.$roomId"
        fun request(email: String) = "home.request.$email"
        fun accept(email: String) = "home.accept.$email"
        fun decline(email: String) = "home.decline.$email"
        fun sent(email: String) = "home.sent.$email"
        fun person(email: String) = "home.person.$email"
        fun restore(roomId: String) = "home.restore.$roomId"
        fun join(roomId: String) = "home.join.$roomId"
        fun searchThread(id: String) = "home.searchThread.$id"
        const val SEARCH_LINK = "home.searchLink"
        const val SEARCH_RECENT = "home.searchRecent"
        fun searchRecent(room: String, thread: String) = "home.searchRecent.$room.$thread"
        fun searchMessage(id: Long) = "home.searchMessage.$id"
        fun invite(roomId: String) = "home.invite.$roomId"
        fun chip(filter: String) = "home.chip.$filter"
        // User center (track D)
        const val USER_CENTER = "home.userCenter"
        fun agentAsk(id: String) = "home.agentAsk.$id"
        fun askApprove(id: String) = "home.askApprove.$id"
        fun askDetails(id: String) = "home.askDetails.$id"
        fun askReply(id: String) = "home.askReply.$id"
    }

    /** The phone's bar at the foot: Inbox · Threads · Salas · DMs (iOS A11y.Tabs). */
    /**
     * "Ícone da sala" (navigation.room-icon-picker), its banner (room-shell.icon-hint) and Nova sala's row
     * (home.new-room-icon): the web's `data-room-icon-*` / `data-new-room-icon` (decocms/chat#1759).
     */
    object RoomIcon {
        const val SHEET = "roomIcon.sheet"
        const val PREVIEW = "roomIcon.preview"
        const val AGENT = "roomIcon.agent"
        const val AGENT_ASK = "roomIcon.agentAsk"
        const val AGENT_ON = "roomIcon.agentOn"
        const val IDEAS = "roomIcon.ideas"
        fun idea(at: Int) = "roomIcon.idea.$at"
        const val MORE = "roomIcon.more"
        const val UPLOAD = "roomIcon.upload"
        const val REMOVE = "roomIcon.remove"
        const val SAVE = "roomIcon.save"
        const val ISSUE = "roomIcon.issue"
        /** Editar sala's icon row: "Trocar ícone" / "Escolher ícone". */
        const val FIELD = "roomIcon.field"
        const val NEW_ROOM = "roomIcon.newRoom"
        const val HINT = "roomIcon.hint"
        const val HINT_OPEN = "roomIcon.hintOpen"
        const val HINT_CLOSE = "roomIcon.hintClose"
    }

    object Tabs {
        const val BAR = "tabs.bar"
        /** "Você", the bar's last item: your settings (web PhoneTabs `profile`). */
        const val PROFILE = "tabs.profile"
        fun tab(id: String) = "tabs.$id"
        /** A wide screen's home: the + (new message) after the search (web ListTopBar `data-list-new`). */
        const val SIDEBAR_NEW = "tabs.sidebar.new"
        /** The Inbox's row pinned on top of both tabs (web ChatPinned `data-chat-pinned`). */
        const val SIDEBAR_PINNED = "tabs.sidebar.pinned"
        /** A DM or group among Pra você's threads (web InboxNav `data-inbox-conversation`). */
        fun sidebarConversation(id: String) = "tabs.sidebar.conversation.$id"
        /** Salas: the list, its search and "Não lidas". */
        const val ROOMS = "tabs.rooms.list"
        const val ROOMS_SEARCH = "tabs.rooms.search"
        const val ROOMS_UNREAD = "tabs.rooms.unread"
        /** The list's empty line (Salas or DMs). */
        const val EMPTY = "tabs.list.empty"
    }

    /** A list's top bar and pills, version B (web list-pills, decocms/chat#1564): the Inbox and a room's threads. */
    object ListPills {
        const val ROW = "listPills.row"
        fun pill(key: String) = "listPills.pill.$key"
        /** The bar's search field and its + (the Inbox's new message, a room's Nova thread). */
        const val SEARCH = "listPills.search"
        const val NEW = "listPills.new"
        /** A room's Nova thread: its first message and its button. */
        const val NEW_THREAD_FIELD = "listPills.newThread.field"
        const val NEW_THREAD_SEND = "listPills.newThread.send"
        /** Nothing under a pill. */
        const val EMPTY = "listPills.empty"
    }

    /** "Nova thread" (decocms/chat#1572, web NewThreadLauncher): the drawer, its room picker and fixed room. */
    object NewThread {
        const val ROOT = "newThread.launcher"
        /** The Inbox's menus: the "Nova thread" row. */
        const val ROW = "newThread.row"
        const val ROOM = "newThread.room"
        const val FIXED = "newThread.fixed"
        const val PICKER = "newThread.rooms"
        const val OPTION = "newThread.room."
    }

    /** "Seus agents" of the Inbox: Agents and Uso e ritmo (iOS A11y.InboxAgents). */
    object InboxAgents {
        const val TABS = "inboxAgents.tabs"
        const val LIST = "inboxAgents.list"
        fun tab(id: String) = "inboxAgents.tab.$id"
        fun agent(id: String) = "inboxAgents.agent.$id"
        fun toggle(id: String) = "inboxAgents.toggle.$id"
        fun ligar(name: String) = "inboxAgents.ligar.$name"
        fun usage(key: String) = "inboxAgents.usage.$key"
        fun pace(key: String) = "inboxAgents.pace.$key"
    }

    /** Esperando você. */
    object Inbox {
        const val LIST = "inbox.list"
        const val FILTER = "inbox.filter"
        const val UNDO = "inbox.undo"
        const val EMPTY = "inbox.empty"
        const val REPLY_FIELD = "inbox.replyField"
        const val SEND = "inbox.send"
        fun item(id: String) = "inbox.item.$id"
        fun reply(id: String) = "inbox.reply.$id"
        fun resolve(id: String) = "inbox.resolve.$id"
        fun approve(id: String) = "inbox.approve.$id"
        fun reject(id: String) = "inbox.reject.$id"
        /** The phone home's Threads tab (web ThreadInbox, iOS `A11y.Inbox`): its list's foot and a row's red number. */
        const val THREADS = "inbox.threads"
        const val MORE = "inbox.more"
        /** A Threads row's long-press menu: "Não tenho interesse". */
        const val DISMISS = "inbox.dismiss"
        /** A Threads row's menu: "Copiar link da thread" and "Marcar como feita" (web ThreadMenu). */
        const val COPY_LINK = "inbox.copyLink"
        const val DONE = "inbox.done"
        /** A Threads row's menu: "Renomear thread" and its one read item ("Marcar como lida" / "Marcar como não lida"). */
        const val RENAME = "inbox.rename"
        const val READ = "inbox.read"
        fun unread(id: String) = "inbox.unread.$id"
    }

    object Onboarding {
        const val STEP = "onboarding.step"
        const val NAME = "onboarding.name"
        const val ROOM = "onboarding.room"
        const val AGENT_CONNECTED = "onboarding.agentConnected"
        const val BACK = "onboarding.back"
        const val SKIP = "onboarding.skip"
        const val NEXT = "onboarding.next"
    }

    object Room {
        /** inbox.chat-room: "Seu Inbox · resumo só seu" under "chat" in your Inbox's bar. */
        const val INBOX_CHAT_SUBTITLE = "room.inboxChatSubtitle"
        /** chat.typing-indicator: "Ana está digitando…" over the composer (iOS A11y.Room.typing). */
        const val TYPING = "room.typing"
        /** chat.unread-divider: "N mensagens não lidas" over the first unread message (iOS A11y.Room.unreadDivider). */
        const val UNREAD_DIVIDER = "room.unreadDivider"
        /** chat.new-messages-pill: ↓ to the newest message, @ to your next unread mention (iOS latest, mentionNext). */
        const val LATEST = "room.latest"
        const val MENTION_NEXT = "room.mentionNext"
        const val ROOT = "room.root"
        const val BACK = "room.back"
        const val DM_FACE = "room.dmFace"
        /** In a room's thread: the room's name before the thread's title on the bar (room-shell.phone-header). */
        const val CRUMB = "room.crumb"
        /** The room's icon in a thread's top bar: opens the room on its threads list (web RoomCrumbLink, decocms/chat#1522). */
        const val ROOM_THREADS_LINK = "room.threadsLink"
        /** On a phone, in a room's thread: the full-width title, the room over the thread's title (room-shell.thread-bar). */
        const val THREAD_CRUMB = "room.threadCrumb"
        /** On a phone, in a room's thread: the bar at the foot, Doc · Apps · Chat · Busca · Mais (room-shell.thread-bar). */
        const val THREAD_BAR = "room.threadBar"
        fun threadBarItem(id: String) = "room.threadBar.$id"
        const val START = "room.start"
        const val START_CLOSE = "room.startClose"
        const val WELCOME = "room.welcome"
        const val WELCOME_NEXT = "room.welcomeNext"
        const val WELCOME_BACK = "room.welcomeBack"
        const val WELCOME_COPY = "room.welcomeCopy"
        const val TIMELINE = "room.timeline"
        const val COMPOSER = "room.composer"
        const val SEND = "room.send"
        const val TITLE = "room.title"
        const val PRESENCE = "room.presence"
        const val OFFLINE = "room.offline"
        /** ds-aviso: the snackbar's button ("Tentar de novo", "Desfazer") and its ✕. */
        const val AVISO_ACTION = "aviso.action"
        const val AVISO_CLOSE = "aviso.close"
        const val THREADS = "room.threads"
        const val THREADS_PANEL = "room.threadsPanel"
        const val SIDEBAR = "room.sidebar"
        const val STATUS = "room.status"
        fun statusChoice(status: String) = "room.statusChoice.$status"
        const val SKELETON = "room.skeleton"
        const val LOST = "room.lost"
        const val LOST_RETRY = "room.lostRetry"
        const val LOST_HOME = "room.lostHome"
        const val NOTICE = "room.notice"
        /** ds-aviso: the connection chip above the composer. */
        const val CONNECTION = "room.connection"
        const val REORDER = "room.reorder"
        const val SUGGESTION_ACCEPT = "room.suggestionAccept"
        const val SUGGESTION_DISMISS = "room.suggestionDismiss"
        const val MORE_THREADS = "room.moreThreads"
        const val RETRY_FOR_YOU = "room.retryForYou"
        /** room-shell.rename-thread / room-sidebar.kill-thread: the open thread's ⋮ items and the rename dialog. */
        const val COPY_THREAD_LINK = "room.copyThreadLink"
        /** The status bar's 🔗 (iOS `A11y.Room.threadLink`). */
        const val THREAD_LINK = "room.threadLink"
        const val RENAME_THREAD = "room.renameThread"
        const val KILL_THREAD = "room.killThread"
        const val RENAME_FIELD = "room.renameField"
        const val RENAME_SAVE = "room.renameSave"
        const val RENAME_CANCEL = "room.renameCancel"
        fun thread(id: String) = "room.thread.$id"
        /** room-sidebar.draft-row: a thread row's "Rascunho: …" line. */
        fun threadDraft(id: String) = "room.thread.$id.draft"
        /** The pencil after the room's name on the bar while main has a draft. */
        const val MAIN_DRAFT = "room.main-draft"
        fun threadCard(epic: String) = "room.threadCard.$epic"
        fun threadCardFile(file: String) = "room.threadCardFile.$file"
        /** room-sidebar.thread-card-news: the card's "N novas" pill (web `data-thread-card-news`). */
        fun threadCardNews(epic: String) = "room.threadCardNews.$epic"
        fun threadCardMenu(epic: String) = "room.threadCardMenu.$epic"
        fun threadCardDismiss(epic: String) = "room.threadCardDismiss.$epic"
        fun threadCardKill(epic: String) = "room.threadCardKill.$epic"
        /**
         * A thread menu's "Renomear thread" and its one read item ("Marcar como lida" / "Marcar como não lida"): a row's
         * long press, a card's, and the open thread's ⋮ ([THREAD_READ_MENU]).
         */
        fun threadRename(epic: String) = "room.threadRename.$epic"
        fun threadRead(epic: String) = "room.threadRead.$epic"
        fun threadCardRename(epic: String) = "room.threadCardRename.$epic"
        fun threadCardRead(epic: String) = "room.threadCardRead.$epic"
        const val THREAD_READ_MENU = "room.threadReadMenu"
        fun threadWaits(epic: String) = "room.threadWaits.$epic"
        fun threadDone(epic: String) = "room.threadDone.$epic"
        fun threadMenu(epic: String) = "room.threadMenu.$epic"
        /** "Deletar thread" in a row's menu. */
        fun killThread(epic: String) = "room.killThread.$epic"
        fun dismissThread(epic: String) = "room.dismissThread.$epic"
        fun threadDrag(epic: String) = "room.threadDrag.$epic"
        fun threadUp(epic: String) = "room.threadUp.$epic"
        fun threadDown(epic: String) = "room.threadDown.$epic"
        fun suggestion(i: Int) = "room.suggestion.$i"
    }

    /** The doc pane (features/docs): mirrors chat-ios `A11y.Doc`. */
    object Doc {
        const val TEXT = "pane.docText"
        const val EDITOR = "doc.editor"
        const val LIVE_EDITOR = "doc.liveEditor"
        const val LIVE_STATUS = "doc.liveStatus"
        const val UNSAVED = "doc.unsaved"
        const val UNSAVED_USE = "doc.unsavedUse"
        const val UNSAVED_COPY = "doc.unsavedCopy"
        const val UNSAVED_DISCARD = "doc.unsavedDiscard"
        const val DONE = "doc.done"
        const val CANCEL = "doc.cancel"
        const val EDIT = "doc.edit"
        const val VERSIONS = "doc.versions"
        const val EXPAND = "doc.expand"
        const val EXIT_FULL = "doc.exitFull"
        const val MENU = "doc.menu"
        const val COPY = "doc.copy"
        const val COPIED = "doc.copied"
        const val SCOPE = "doc.scope"
        const val MERMAID = "doc.mermaid"
        const val CARD = "doc.card"
        const val TABLE_TOGGLE = "doc.tableToggle"
        const val TABLE_CARDS = "doc.tableCards"
        const val TABLE_GRID = "doc.tableGrid"
        const val APP_SIZE = "doc.appSize"
        const val APP_OPEN = "doc.appOpen"
        const val OLD_VERSION = "doc.oldVersion"
        const val RESTORE = "doc.restore"
        const val CURRENT = "doc.current"
        const val RESTORE_CONFIRM = "doc.restoreConfirm"
        const val IN_CHAT = "doc.inChat"
        const val VERSION_PILL = "doc.versionPill"
        const val LIVE = "doc.live"
        const val EMPTY = "doc.empty"
        fun app(name: String) = "doc.app.$name"
        fun appSize(size: String) = "doc.appSize.$size"
        fun version(id: Long) = "doc.version.$id"
    }

    /** Tarefas (features/docs): mirrors chat-ios `A11y.Tasks`. */
    object Tasks {
        const val PROGRESS = "tasks.progress"
        const val TITLE = "tasks.title"
        const val OWNER = "tasks.owner"
        const val DUE = "tasks.due"
        const val DELETE = "tasks.delete"
        const val SAVE = "tasks.save"
        fun toggle(id: String) = "tasks.toggle.$id"
        fun row(id: String) = "tasks.row.$id"
        fun owner(email: String) = "tasks.owner.$email"
    }

    /** The room's panes (features/room RoomPane): the bar's buttons, ⋮, and each pane's content. */
    object Pane {
        const val MORE = "pane.more"
        const val CLOSE = "pane.close"
        const val CHIP = "pane.chip"
        const val INVITE_EMAIL = "pane.inviteEmail"
        const val INVITE = "pane.invite"
        const val ORG_OPEN = "pane.orgOpen"
        const val CONFIRM_REMOVE = "pane.confirmRemove"
        const val TEAM_USAGE = "pane.teamUsage"
        const val CONFIRM_CANCEL_INVITE = "pane.confirmCancelInvite"
        const val CONFIRM_DECLINE = "pane.confirmDecline"
        const val SEARCH_FIELD = "pane.searchField"
        const val SEARCH_PEOPLE = "pane.searchPeople"
        const val SEARCH_MORE = "pane.searchMore"
        const val SEARCH_EMPTY = "pane.searchEmpty"
        const val DELETE_DECISION = "pane.deleteDecision"
        const val CONFIRM_DELETE_DECISION = "pane.confirmDeleteDecision"
        const val NEW_REMINDER = "pane.newReminder"
        const val REMINDER_NAME = "pane.reminderName"
        const val REMINDER_TEXT = "pane.reminderText"
        const val SAVE_REMINDER = "pane.saveReminder"
        const val CONFIRM_DELETE_REMINDER = "pane.confirmDeleteReminder"
        /** The button that opens a pane: `pane.open.doc`, `pane.open.people`… */
        fun open(pane: String) = "pane.open.$pane"
        /** The open pane's content. */
        fun view(pane: String) = "pane.view.$pane"
        fun person(email: String) = "pane.person.$email"
        fun personMenu(email: String) = "pane.personMenu.$email"
        fun dm(email: String) = "pane.dm.$email"
        fun remove(email: String) = "pane.remove.$email"
        fun guest(email: String) = "pane.guest.$email"
        fun guestMenu(email: String) = "pane.guestMenu.$email"
        fun allow(email: String) = "pane.allow.$email"
        fun decline(email: String) = "pane.decline.$email"
        /** A person's agent chip in Pessoas and the sheet it opens (design "B"; chat-ios A11y.Pane). */
        fun teamChip(email: String) = "pane.teamChip.$email"
        fun teamSheet(email: String) = "pane.teamSheet.$email"
        fun teamLead(key: String) = "pane.teamLead.$key"
        fun teamAgent(key: String) = "pane.teamAgent.$key"
        fun teamStatus(key: String) = "pane.teamStatus.$key"
        fun teamPace(window: String) = "pane.teamPace.$window"
        fun searchPerson(email: String) = "pane.searchPerson.$email"
        fun searchPersonOption(email: String) = "pane.searchPersonOption.$email"
        fun searchHit(id: Long) = "pane.searchHit.$id"
        fun decision(id: Long) = "pane.decision.$id"
        fun reminder(id: String) = "pane.reminder.$id"
        fun reminderOn(id: String) = "pane.reminderOn.$id"
        fun reminderError(id: String) = "pane.reminderError.$id"
        fun reminderMenu(id: String) = "pane.reminderMenu.$id"
    }

    /** The ✻ pane and Adicionar agent (chat-ios A11y.Agents). */
    object Agents {
        const val STATE = "agents.state"
        const val TOGGLE = "agents.toggle"
        const val ADD = "agents.add"
        const val COPY_SETUP = "agents.copySetup"
        const val SETUP_DONE = "agents.setupDone"
        const val LIMITS = "agents.limits"
        const val PLACE = "agents.place"
        const val NAME = "agents.name"
        const val MACHINE = "agents.machine"
        const val KIND = "agents.kind"
        const val CREATE = "agents.create"
        const val QUEUE_EMPTY = "agents.queueEmpty"
        const val QUEUE_DISMISS_STATUS = "agents.queueDismissStatus"
        const val QUEUE_REVIEWED = "agents.queueReviewed"
        const val ERROR = "agents.error"
        /** Configurações › Seus agents conectados (track D). */
        const val GRANTS = "agents.grants"
        fun revoke(id: String) = "agents.revoke.$id"
        fun place(place: String) = "agents.place.$place"
        /** agents.add-wizard (chat-ios AddAgentSheet; web data-agent-wizard*). */
        const val WIZARD = "agents.wizard"
        const val WIZARD_STEP = "agents.wizardStep"
        const val WIZARD_BACK = "agents.wizardBack"
        const val WIZARD_CLOSE = "agents.wizardClose"
        const val MORE = "agents.more"
        /** The in-app connect prompt's line (web data-welcome-prompt). */
        const val PROMPT_LINE = "agents.promptLine"
        fun pick(machine: String, kind: String) = "agents.pick.$machine.$kind"
        fun wizardMachine(id: String) = "agents.wizardMachine.$id"
        fun way(key: String) = "agents.way.$key"
        fun delivery(id: String) = "agents.delivery.$id"
        fun mine(id: String) = "agents.mine.$id"
        /** agents.status (decocms/chat#1616): the header under "Seus agents", a row's status line and its one button. */
        const val MINE_SUMMARY = "agents.mineSummary"
        fun status(id: String) = "agents.status.$id"
        fun statusAction(id: String) = "agents.statusAction.$id"
        fun other(id: String) = "agents.other.$id"
        fun menu(id: String) = "agents.menu.$id"
        fun rename(id: String) = "agents.rename.$id"
        fun remove(id: String) = "agents.remove.$id"
        fun queued(id: Long) = "agents.queued.$id"
        fun dismiss(id: Long) = "agents.dismiss.$id"
    }

    /** Agents na nuvem (chat-ios A11y.Sandboxes). */
    object Sandboxes {
        const val CREATE = "sandboxes.create"
        const val NAME = "sandboxes.name"
        const val NOT_CONNECTED = "sandboxes.notConnected"
        const val EMPTY = "sandboxes.empty"
        const val LOG_VIEW = "sandboxes.logView"
        const val TERMINAL_VIEW = "sandboxes.terminalView"
        const val TERMINAL_SCREEN = "sandboxes.terminalScreen"
        const val TERMINAL_STATUS = "sandboxes.terminalStatus"
        const val INPUT = "sandboxes.input"
        const val SEND = "sandboxes.send"
        /** Configurações › Agents na nuvem (track D). */
        const val KEY = "sandboxes.key"
        const val SAVE_KEY = "sandboxes.saveKey"
        const val TOKEN = "sandboxes.token"
        const val SAVE_TOKEN = "sandboxes.saveToken"
        const val STUDIO_ORG = "sandboxes.studioOrg"
        const val STUDIO_CREATE = "sandboxes.studioCreate"
        fun card(id: String) = "sandboxes.card.$id"
        fun state(id: String) = "sandboxes.state.$id"
        fun cost(id: String) = "sandboxes.cost.$id"
        fun power(id: String) = "sandboxes.power.$id"
        fun setup(id: String) = "sandboxes.setup.$id"
        fun log(id: String) = "sandboxes.log.$id"
        fun terminal(id: String) = "sandboxes.terminal.$id"
        fun remove(id: String) = "sandboxes.remove.$id"
        fun key(key: String) = "sandboxes.key.$key"
        fun project(id: String) = "sandboxes.project.$id"
    }

    /** Arquivos and Fixados (features/files, features/pins). Tags as chat-ios `A11y.Files` / `A11y.Pane.file/pin`. */
    object Files {
        const val UPLOAD = "files.upload"
        const val UP = "files.up"
        const val PIN_LINK = "files.pinLink"
        const val PIN_URL = "files.pinURL"
        const val PIN_SAVE = "files.pinSave"
        const val TEXT = "files.text"
        const val VIEWER = "files.viewer"
        const val VIEWER_CLOSE = "files.viewerClose"
        const val VIEWER_MENU = "files.viewerMenu"
        const val VIEWER_POSITION = "files.viewerPosition"
        const val VERSION_PICKER = "files.versionPicker"
        const val THREAD_FILES = "files.threadFiles"
        const val LIVE = "files.live"
        const val LIVE_CLOSE = "files.liveClose"
        const val LIVE_RELOAD = "files.liveReload"
        fun tab(id: String) = "files.tab.$id"
        fun folder(name: String) = "files.folder.$name"
        fun versions(name: String) = "files.versions.$name"
        fun version(id: String) = "files.version.$id"
        fun threadFile(id: String) = "files.threadFile.$id"
        fun pinFile(id: String) = "files.pinFile.$id"
        fun pinned(id: String) = "files.pinned.$id"
        /** A file row in Arquivos (`pane.file.<id>`). */
        fun file(id: String) = "pane.file.$id"
        /** A pin in Fixados (`pane.pin.<id>`). */
        fun pin(id: String) = "pane.pin.$id"
        fun unpin(id: String) = "files.unpin.$id"
    }

    /** Apps and MCP connections (features/apps). Tags as chat-ios `A11y.Apps`. */
    object Apps {
        const val WEB = "apps.web"
        const val RELOAD = "apps.reload"
        const val EXPAND = "apps.expand"
        const val CLOSE_FULL = "apps.closeFull"
        const val CLOSE = "apps.close"
        const val CONNECT = "apps.connect"
        const val EMPTY = "apps.empty"
        const val CONNECT_SAVE = "apps.connectSave"
        const val URL = "apps.url"
        const val CONFIRM_REMOVE = "apps.confirmRemove"
        const val CONSENT = "apps.consent"
        const val ALLOW = "apps.allow"
        const val DENY = "apps.deny"
        const val SIGNIN_WEB = "apps.signinWeb"
        fun room(name: String) = "apps.room.$name"
        fun app(cid: String, tool: String) = "apps.app.$cid.$tool"
        fun signin(cid: String) = "apps.signin.$cid"
        fun signout(cid: String) = "apps.signout.$cid"
        fun remove(cid: String) = "apps.remove.$cid"
        fun tools(cid: String) = "apps.tools.$cid"
    }

    object Settings {
        const val ROOT = "settings.root"
        const val PROFILE = "settings.profile"
    }

    object Profile {
        const val ROOT = "profile.root"
        const val MISSING = "profile.missing"
        const val ERROR = "profile.error"
        const val CARD = "profile.card"
        const val TITLE = "profile.title"
        const val OPEN = "profile.open"
        const val DAYS = "profile.days"
        const val LIMITS = "profile.limits"
        fun axis(axis: String) = "profile.axis.$axis"
        fun badge(axis: String) = "profile.badge.$axis"
    }

    /** Configurações and the account (chat-ios A11y.Account). */
    object Account {
        const val SETTINGS = "account.settings"
        const val OPEN = "account.open"
        const val MY_PROFILE = "account.myProfile"
        const val MENU_SIGN_OUT = "account.menuSignOut"
        const val SIGN_OUT_ALL = "account.signOutAll"
        const val DELETE_ACCOUNT = "account.deleteAccount"
        const val DELETE_ACCOUNT_SHEET = "account.deleteAccount.sheet"
        const val DELETE_ACCOUNT_EMAIL = "account.deleteAccount.email"
        const val DELETE_ACCOUNT_DETAILS = "account.deleteAccount.details"
        const val DONE = "account.done"
        const val STATUS = "account.status"
        const val PHOTO = "account.photo"
        const val NAME = "account.name"
        const val HANDLE = "account.handle"
        const val PUBLIC_PROFILE = "account.public"
        const val THEME = "account.theme"
        fun theme(key: String) = "account.theme.$key"
        const val LANGUAGE = "account.language"
        fun language(tag: String) = "account.language.$tag"
        const val FACE_ID = "account.faceID"
        const val SOUND = "account.sound"
        const val NOTIFICATIONS = "account.notifications"
        const val NOTIFICATIONS_HINT = "account.notificationsHint"
        const val NOTIFICATIONS_HELP = "account.notificationsHelp"
        const val NOTIFICATIONS_SETTINGS = "account.notificationsSettings"
        const val LOGINS = "account.logins"
        const val PROFILE = "account.profile"
        const val LOCK = "account.lock"
        const val UNLOCK = "account.unlock"
    }

    /** A room opened from a link: access, invite, missing (chat-ios A11y.Gate). */
    object Gate {
        const val ROOT = "gate.root"
        const val ASK = "gate.ask"
        const val ASKED = "gate.asked"
        const val ACCEPT = "gate.accept"
        const val DECLINE = "gate.decline"
        const val MISSING = "gate.missing"
        const val HOME = "gate.home"
    }

    object System {
        const val OFFLINE = "system.offline"
    }

    /** The conversation (features/chat). Tag strings match chat-ios `A11y.Room` / `Interactive` / `Forward`. */
    object Chat {
        /** chat.day-pill: the floating day at the top of the list while you scroll (iOS `A11y.Room.dayPillFloating`). */
        const val DAY_PILL = "chat.dayPill"
        /** inbox.chat-room: chat's "Aviso oficial" and "só você vê" beside the time in your Inbox. */
        const val MARK_NOTICE = "chat.mark.notice"
        const val MARK_PRIVATE = "chat.mark.private"
        /** inbox.agent-off-composer: the bar in the composer's place, and its "Ligar". */
        const val AGENT_OFF = "chat.agentOff"
        const val AGENT_OFF_ON = "chat.agentOff.on"
        /** "Pedir de novo" / "Ligar <agent>" under your request an agent stopped on (web `data-resume="ask"|"turn-on"`). */
        fun resumeAsk(id: Long) = "chat.resume.ask.$id"
        fun resumeTurnOn(id: Long) = "chat.resume.turnOn.$id"
        /** A broadcast's thread (core/chat/Broadcast.kt): its card on top, its Feito/Ciente button, done, the end line. */
        const val BROADCAST_CARD = "room.broadcast.card"
        const val BROADCAST_DONE = "room.broadcast.done"
        const val BROADCAST_DONE_MARK = "room.broadcast.doneMark"
        /** "Marcar como feito" / "Ciente" on a broadcast's thread card in the DM (web data-thread-card-done). */
        fun broadcastCardDone(epic: String) = "room.broadcast.card-done.$epic"
        const val BROADCAST_END = "room.broadcast.end"
        const val SEND_ERROR = "room.sendError"
        const val OLDER = "room.older"
        const val REPLY_BAR = "room.replyBar"
        /** chat.optimistic-send: an unsent message of yours, its "Não enviada" line, Tentar de novo and Apagar. */
        const val OUTGOING = "room.outgoing"
        const val NOT_SENT = "room.not-sent"
        const val RESEND = "room.resend"
        const val DISCARD_UNSENT = "room.discard-unsent"
        const val ACTION_REPLY = "room.action.reply"
        const val ACTION_THREAD = "room.action.thread"
        const val ACTION_SELECT = "room.action.select"
        const val ACTION_FORWARD = "room.action.forward"
        const val ACTION_EDIT = "room.action.edit"
        const val ACTION_DELETE = "room.action.delete"
        const val ACTION_COPY = "room.action.copy"
        const val ACTION_LINK = "room.action.link"
        const val CONFIRM_DELETE = "room.confirmDelete"
        const val EDIT_BAR = "room.editBar"
        const val UNDO_THREAD = "room.undoThread"
        const val SELECTION_BAR = "room.selectionBar"
        const val COPY_SELECTION = "room.copySelection"
        const val FORWARD_SELECTION = "room.forwardSelection"
        const val ATTACH = "room.attach"
        const val EMOJI = "room.emoji"
        const val DICTATE = "room.dictate"
        const val THREAD_END = "room.threadEnd"
        const val SKELETON = "room.skeleton"
        const val NOTICE = "room.notice"
        const val EMPTY = "room.empty"
        const val ACTIONS = "room.actions"
        const val EMOJI_SEARCH = "emoji.search"
        const val LISTENING = "room.listening"
        const val APP_QUOTES = "room.appQuotes"
        fun appQuote(i: Int) = "room.appQuote.$i"
        fun appQuoteRemove(i: Int) = "room.appQuoteRemove.$i"
        const val DISCARD_DICTATION = "room.discardDictation"
        const val ORPHANS = "room.orphanDrafts"
        const val ORPHAN_DIALOG = "room.orphanDialog"
        const val ORPHAN_COPY = "room.orphanCopy"
        const val ORPHAN_DISCARD = "room.orphanDiscard"
        fun orphan(thread: String) = "room.orphan.$thread"
        fun attachment(id: String) = "room.attachment.$id"
        fun file(id: String) = "room.file.$id"
        /** ▶ / ❚❚ on an audio file's card. */
        fun audio(id: String) = "room.audio.$id"
        fun message(id: Long) = "room.message.$id"
        fun messageFold(id: Long) = "room.messageFold.$id"
        fun quote(id: Long) = "room.quote.$id"
        fun avatar(id: Long) = "room.avatar.$id"
        /** chat.receipts: the faces under a message, and the "Visto por" list they open. */
        fun seen(id: Long) = "room.seen.$id"
        const val SEEN_BY = "room.seenBy"
        fun reaction(id: Long, emoji: String) = "room.reaction.$id.$emoji"
        fun quickReaction(emoji: String) = "room.quickReaction.$emoji"
        fun emoji(emoji: String) = "emoji.$emoji"
    }

    /** chat's summary of the day in the smart Inbox (decocms/chat #1355; web data-brief-*). */
    object Brief {
        fun root(message: Long) = "brief.$message"
        fun need(key: String) = "brief.need.$key"
        const val NEEDS_MORE = "brief.needsMore"
        /** v5 (decocms/chat#1674): the boxes, "voltou: …", "Triar agora" on top and "Feito aqui". */
        const val NEEDS = "brief.needs"
        fun back(key: String) = "brief.back.$key"
        const val CTA = "brief.cta"
        const val HANDLED = "brief.handled"
        /** inbox.done-one-by-one: the "Parecem concluídas" box and a "parece concluída" row. */
        const val DONE_LIST = "brief.doneList"
        const val DONE_MORE = "brief.doneMore"
        fun done(key: String) = "brief.done.$key"
        const val CONCLUDE = "brief.conclude"
        const val STUCK_LIST = "brief.stuckList"
        const val STUCK_MORE = "brief.stuckMore"
        fun stuck(key: String) = "brief.stuck.$key"
        /** A long press on a row: its actions in a sheet (web data-brief-sheet-*). */
        const val SHEET = "brief.sheet"
        const val SHEET_OPEN = "brief.sheet.open"
        const val SHEET_CONCLUDE = "brief.sheet.conclude"
        const val SHEET_SNOOZE = "brief.sheet.snooze"
        const val SHEET_DISMISS = "brief.sheet.dismiss"
        const val SHEET_KEEP = "brief.sheet.keep"
        const val SHEET_CANCEL = "brief.sheet.cancel"
        /** inbox.brief-dismiss-rest: "Dispensar N paradas…" and its list. */
        const val SWEEP_OPEN = "brief.sweepOpen"
        const val SWEEP = "brief.sweep"
        fun sweepRow(key: String) = "brief.sweep.$key"
        const val SWEEP_CANCEL = "brief.sweep.cancel"
        const val SWEEP_CONFIRM = "brief.sweep.confirm"
        /** The end: "Tudo em dia" (card, then one line). */
        const val END_CARD = "brief.end.card"
        const val COUNTS = "brief.counts"
        const val NEXT = "brief.next"
        const val BACK_LINK = "brief.backLink"
        fun remind(key: String) = "brief.remind.$key"
        const val REMIND_CANCEL = "brief.remindCancel"
        const val REMIND_SEND = "brief.remindSend"
        const val TRIAGE = "brief.triage"
        fun card(key: String) = "brief.card.$key"
        const val PROGRESS = "brief.progress"
        const val ACT_CONCLUDE = "brief.act.conclude"
        const val ACT_SNOOZE = "brief.act.snooze"
        const val ACT_REPLY = "brief.act.reply"
        const val ACT_NEXT = "brief.act.next"
        const val ACT_KEEP = "brief.act.keep"
        const val ACT_OPEN = "brief.act.open"
        const val ACT_STOP = "brief.act.stop"
        const val END = "brief.end"
        const val BACK = "brief.back"
        const val ERROR = "brief.error"
        /** decocms/chat#1763: the 5 s "Desfazer" bar, "N dispensadas · ver", "Dispensadas hoje", "Feito hoje". */
        const val UNDO = "brief.undo"
        const val DISMISSED_OPEN = "brief.dismissedOpen"
        const val DISMISSED = "brief.dismissed"
        const val DISMISSED_CLOSE = "brief.dismissed.close"
        const val DISMISSED_LINK = "brief.dismissedLink"
        fun dismissedRow(key: String) = "brief.dismissed.$key"
        fun bringBack(key: String) = "brief.bringBack.$key"
        const val DONE_TODAY = "brief.doneToday"
    }

    /** inbox.triage-focus: "Triar agora" as a focus mode (web data-triage-*, decocms/chat #1618/#1643/#1648). */
    object Triage {
        const val ROOT = "triage.focus"
        fun item(key: String) = "triage.item.$key"
        const val PROGRESS = "triage.progress"
        const val POSITION = "triage.position"
        const val EXIT = "triage.exit"
        const val OPEN = "triage.open"
        const val TITLE = "triage.title"
        const val SUMMARY = "triage.summary"
        const val FILES = "triage.files"
        fun stamp(did: String) = "triage.stamp.$did"
        const val THREAD = "triage.thread"
        const val OLDER = "triage.older"
        const val CONCLUDE = "triage.key.E"
        const val SNOOZE = "triage.key.S"
        const val REPLY = "triage.key.R"
        const val KEEP = "triage.key.M"
        const val DISMISS = "triage.key.D"
        const val BACK = "triage.back"
        /** "voltou: nova resposta": it came back to the queue after you acted on it (decocms/chat#1763). */
        const val ANSWERED = "triage.answered"
        const val HINT = "triage.hint"
        fun snoozeOption(i: Int) = "triage.snooze.$i"
        const val REPLY_FIELD = "triage.replyField"
        const val SEND = "triage.send"
        const val SUGGESTION = "triage.suggestion"
        const val SENDING = "triage.sending"
        const val SAVE_FAILED = "triage.saveFailed"
        const val ERROR = "triage.error"
    }

    object Interactive {
        const val HISTORY = "interactive.history"
        const val POLL_QUESTION = "interactive.pollQuestion"
        const val POLL_POST = "interactive.pollPost"
        const val POLL_CREATE = "interactive.pollCreate"
        const val WORKERS = "interactive.workers"
        const val PRODUCTION = "interactive.production"
        const val ACTION_HISTORY = "interactive.actionHistory"
        fun option(id: Long, option: String) = "interactive.option.$id.$option"
        fun other(id: Long) = "interactive.other.$id"
        fun vote(poll: String, i: Int) = "interactive.vote.$poll.$i"
        fun closePoll(poll: String) = "interactive.closePoll.$poll"
        fun card(id: Long) = "interactive.card.$id"
        fun chart(id: Long) = "interactive.chart.$id"
        fun button(id: Long, label: String) = "interactive.button.$id.$label"
        /** The answer to a card's or a permission's buttons: on its way / not sent (ds-aviso, linha inline). */
        fun sending(id: Long) = "interactive.sending.$id"
        fun notSent(id: Long) = "interactive.notSent.$id"
        fun footer(id: Long) = "interactive.footer.$id"
        fun embed(id: String) = "interactive.embed.$id"
        fun embedFull(id: String) = "interactive.embedFull.$id"
        fun pollOption(i: Int) = "interactive.pollOption.$i"
        fun mention(email: String) = "interactive.mention.$email"
        fun threadMention(id: String) = "interactive.threadMention.$id"
        fun call(id: Long) = "interactive.call.$id"
    }

    /** features/call: the room's call (stage, controls, the "Na call" strip, the ring). */
    object Call {
        const val START_PLAIN = "call.startPlain"
        const val STAGE = "call.stage"
        const val JOINING = "call.joining"
        const val ERROR = "call.error"
        const val RETRY = "call.retry"
        const val MIC = "call.mic"
        const val CAMERA = "call.camera"
        const val FLIP = "call.flip"
        const val SHARE = "call.share"
        const val MORE = "call.more"
        const val HANG_UP = "call.hangUp"
        const val PEOPLE = "call.people"
        const val RECORDING = "call.recording"
        const val FULLSCREEN = "call.fullscreen"
        const val NOISE = "call.noise"
        const val HEAR_ME = "call.hearMe"
        const val MIC_LEVEL = "call.micLevel"
        const val VOLUME = "call.volume"
        const val SILENCE = "call.silence"
        const val NOTICE = "call.notice"
        const val LIMIT = "call.limit"
        const val MEET_OPEN = "call.meetOpen"
        const val MEET_LINK = "call.meetLink"
        const val MEET_SEND = "call.meetSend"
        const val STRIP = "call.strip"
        const val STRIP_MIC = "call.strip.mic"
        const val STRIP_HANG_UP = "call.strip.hangUp"
        const val RING = "call.ring"
        const val RING_ANSWER = "call.ring.answer"
        const val RING_DECLINE = "call.ring.decline"
        const val CONSENT_YES = "call.consent.yes"
        const val CONSENT_NO = "call.consent.no"
        const val CAMERA_DIALOG = "call.cameraDialog"
        const val CAMERA_CONFIRM = "call.cameraConfirm"
        const val CAMERA_MIRROR = "call.cameraMirror"
        fun tile(email: String) = "call.tile.$email"
        fun output(kind: String) = "call.output.$kind"
        fun input(kind: String) = "call.input.$kind"
        fun joinLine(id: Long) = "call.joinLine.$id"
        fun badge(room: String) = "call.badge.$room"
        fun blur(level: String) = "call.blur.$level"
    }

    object Forward {
        const val TEXT = "forward.text"
        const val SEND = "forward.send"
        const val SEARCH = "forward.search"
        fun room(id: String) = "forward.room.$id"
    }

    /** Moving between rooms (track I): the switcher, links, history, the rail's order and folders. */
    object Nav {
        const val SWITCHER = "nav.switcher"
        const val SWITCHER_OPEN = "nav.switcherOpen"
        const val SWITCHER_HOME = "nav.switcherHome"
        fun switcherRoom(id: String) = "nav.switcherRoom.$id"
        const val ORDER = "nav.order"
        const val MOVE = "nav.move"
        const val MOVE_UP = "nav.moveUp"
        const val MOVE_DOWN = "nav.moveDown"
        const val NEW_FOLDER = "nav.newFolder"
        const val TAKE_OUT = "nav.takeOut"
        const val FOLDER_READ = "nav.folderRead"
        const val FOLDER_SETTINGS = "nav.folderSettings"
        const val FOLDER_NAME = "nav.folderName"
        const val FOLDER_SAVE = "nav.folderSave"
        const val FOLDERS_CLOSE = "nav.foldersClose"
        const val FOLDER_RENAME = "nav.folderRename"
        const val FOLDER_DELETE = "nav.folderDelete"
        const val FOLDER_NAME_CANCEL = "nav.folderNameCancel"
        const val FOLDER_TINTS = "nav.folderTints"
        const val REORDER = "nav.reorder"
        const val MOVE_SHEET = "nav.moveSheet"
        const val MOVE_CANCEL = "nav.moveCancel"
        const val NO_FOLDERS = "nav.noFolders"
        fun folderMore(id: String) = "nav.folderMore.$id"
        const val RAIL = "nav.rail"
        fun call(id: String) = "nav.call.$id"
        fun mention(id: String) = "nav.mention.$id"
        fun folder(id: String) = "nav.folder.$id"
        fun toFolder(id: String) = "nav.toFolder.$id"
        fun drag(id: String) = "nav.drag.$id"
    }

    /** navigation.rail: the phone's rail (Discord's servers column) and the shell around it. */
    object Rail {
        const val ROOT = "rail.root"
        const val INBOX = "rail.inbox"
        const val INBOX_COUNT = "rail.inboxCount"
        const val WORKING = "rail.working"
        const val COMPANY = "rail.company"
        const val SEARCH = "rail.search"
        const val PLUS = "rail.plus"
        const val ACCOUNT = "rail.account"
        const val GUIDE = "rail.guide"
        const val WHATS_NEW = "rail.whatsNew"
        /** The strip by the left edge of a full-screen thread: drag right to see the rail over it. */
        const val EDGE = "rail.edge"
        /** The rail over a full-screen thread, and the scrim that closes it. */
        const val PEEK = "rail.peek"
        const val SCRIM = "rail.scrim"
        /** The main area with nothing selected (its tabs: [Tabs]). */
        const val HOME = "shell.home"
        /** Wide: the home's lists beside an open conversation (list-detail, web AppShell). */
        const val HOME_BESIDE = "shell.home.beside"
        const val ROOM = "shell.room"
        fun room(id: String) = "rail.room.$id"
        fun dm(id: String) = "rail.dm.$id"
        fun folder(id: String) = "rail.folder.$id"
        /** navigation.rail-active: a folder's "+N", and the rooms outside folders' "Outras salas (N)". */
        fun quiet(folder: String) = "rail.quiet.$folder"
        const val OTHERS = "rail.others"
        /** The search with only those rooms, and a row's "Ligar agent". */
        const val OTHERS_LIST = "rail.others.list"
        fun agentOn(id: String) = "rail.agentOn.$id"
        fun pill(id: String) = "rail.pill.$id"
    }
}
