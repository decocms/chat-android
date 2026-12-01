package cx.deco.android.features.home

import android.content.Context
import androidx.core.content.edit

/** Whether the first-run steps were finished or skipped on this device (iOS `Onboarding.done`). */
interface OnboardingStore {
    var done: Boolean
}

class PrefsOnboardingStore(context: Context) : OnboardingStore {
    private val prefs = context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE)
    override var done: Boolean
        get() = prefs.getBoolean(KEY, false)
        set(value) = prefs.edit { putBoolean(KEY, value) }

    private companion object {
        const val KEY = "onboarding.done"
    }
}
