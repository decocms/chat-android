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
    }

    object Inbox {
        const val LIST = "inbox.list"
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

    object Settings {
        const val ROOT = "settings.root"
        const val PROFILE = "settings.profile"
    }

    object Profile {
        const val ROOT = "profile.root"
    }
}
