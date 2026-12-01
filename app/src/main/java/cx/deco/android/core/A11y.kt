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

    object Room {
        const val ROOT = "room.root"
        const val BACK = "room.back"
    }

    object Settings {
        const val ROOT = "settings.root"
        const val PROFILE = "settings.profile"
    }

    object Profile {
        const val ROOT = "profile.root"
    }
}
