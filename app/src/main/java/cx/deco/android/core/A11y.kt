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
        const val NEW_ROOM = "home.newRoom"
        const val NEW_ROOM_TEXT = "home.newRoomText"
        const val NEW_ROOM_CREATE = "home.newRoomCreate"
        const val NEW_MESSAGE = "home.newMessage"
        const val NEW_MESSAGE_SEARCH = "home.newMessageSearch"
        const val WRITE_TO = "home.writeTo"
        const val REQUEST_SENT = "home.requestSent"
        const val ARCHIVED = "home.archived"
        const val ARCHIVED_LIST = "home.archivedList"
        const val COMPANY = "home.company"
        const val COMPANY_LIST = "home.companyList"
        const val MARK_READ = "home.markRead"
        const val COPY_LINK = "home.copyLink"
        const val EDIT = "home.edit"
        const val EDIT_TITLE = "home.editTitle"
        const val EDIT_SAVE = "home.editSave"
        const val ARCHIVE = "home.archive"
        const val CONFIRM_ARCHIVE = "home.confirmArchive"
        const val LEAVE = "home.leave"
        const val CONFIRM_LEAVE = "home.confirmLeave"
        const val ASK = "home.ask"
        const val ASK_SEND = "home.askSend"
        const val ROUTE_NEW = "home.routeNew"
        const val CENTER_COUNT = "home.centerCount"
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
        fun searchMessage(id: Long) = "home.searchMessage.$id"
        fun invite(roomId: String) = "home.invite.$roomId"
        fun chip(filter: String) = "home.chip.$filter"
        fun routePick(roomId: String) = "home.routePick.$roomId"
        // User center (track D)
        const val USER_CENTER = "home.userCenter"
        fun agentAsk(id: String) = "home.agentAsk.$id"
        fun askApprove(id: String) = "home.askApprove.$id"
        fun askDetails(id: String) = "home.askDetails.$id"
        fun askReply(id: String) = "home.askReply.$id"
    }

    /** Esperando você. */
    object Inbox {
        const val LIST = "inbox.list"
        const val FILTER = "inbox.filter"
        const val UNDO = "inbox.undo"
        const val REPLY_FIELD = "inbox.replyField"
        const val SEND = "inbox.send"
        fun item(id: String) = "inbox.item.$id"
        fun reply(id: String) = "inbox.reply.$id"
        fun resolve(id: String) = "inbox.resolve.$id"
        fun approve(id: String) = "inbox.approve.$id"
        fun reject(id: String) = "inbox.reject.$id"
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
        const val ROOT = "room.root"
        const val BACK = "room.back"
        const val TIMELINE = "room.timeline"
        const val COMPOSER = "room.composer"
        const val SEND = "room.send"
        const val TITLE = "room.title"
        const val PRESENCE = "room.presence"
        const val OFFLINE = "room.offline"
        const val THREADS = "room.threads"
        const val THREAD_TABS = "room.threadTabs"
        const val SIDEBAR = "room.sidebar"
        const val STATUS = "room.status"
        const val SKELETON = "room.skeleton"
        const val LOST = "room.lost"
        const val LOST_RETRY = "room.lostRetry"
        const val LOST_HOME = "room.lostHome"
        const val NOTICE = "room.notice"
        const val REORDER = "room.reorder"
        const val SUGGESTION_ACCEPT = "room.suggestionAccept"
        const val SUGGESTION_DISMISS = "room.suggestionDismiss"
        const val MORE_THREADS = "room.moreThreads"
        fun thread(id: String) = "room.thread.$id"
        fun threadCard(epic: String) = "room.threadCard.$epic"
        fun threadWaits(epic: String) = "room.threadWaits.$epic"
        fun threadDone(epic: String) = "room.threadDone.$epic"
        fun threadMenu(epic: String) = "room.threadMenu.$epic"
        fun threadUp(epic: String) = "room.threadUp.$epic"
        fun threadDown(epic: String) = "room.threadDown.$epic"
        fun tab(tab: String) = "room.tab.$tab"
        fun suggestion(i: Int) = "room.suggestion.$i"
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
        const val CONFIRM_CANCEL_INVITE = "pane.confirmCancelInvite"
        const val CONFIRM_DECLINE = "pane.confirmDecline"
        const val SEARCH_FIELD = "pane.searchField"
        const val SEARCH_MORE = "pane.searchMore"
        const val SEARCH_EMPTY = "pane.searchEmpty"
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
        fun agent(id: String) = "pane.agent.$id"
        fun searchPerson(email: String) = "pane.searchPerson.$email"
        fun searchHit(id: Long) = "pane.searchHit.$id"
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
        const val ERROR = "agents.error"
        /** Configurações › Seus agents conectados (track D). */
        const val GRANTS = "agents.grants"
        fun revoke(id: String) = "agents.revoke.$id"
        fun place(place: String) = "agents.place.$place"
        fun delivery(id: String) = "agents.delivery.$id"
        fun mine(id: String) = "agents.mine.$id"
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
        const val NOT_CONNECTED = "sandboxes.notConnected"
        const val EMPTY = "sandboxes.empty"
        const val LOG_VIEW = "sandboxes.logView"
        const val TERMINAL_VIEW = "sandboxes.terminalView"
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
        const val READ_RECEIPTS = "account.readReceipts"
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
}
