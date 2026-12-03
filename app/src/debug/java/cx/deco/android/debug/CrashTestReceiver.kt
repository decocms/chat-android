package cx.deco.android.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Debug builds only: a test crash, to check that crash reports reach Crashlytics (Firebase
 * project deco-chat-android). It turns this install's crash reports on (debug builds start with
 * them off, see app/build.gradle.kts), then crashes the app:
 *
 *   adb shell am broadcast -n cx.deco.android/.debug.CrashTestReceiver              # a Kotlin exception
 *   adb shell am broadcast -n cx.deco.android/.debug.CrashTestReceiver --es kind native   # SIGABRT (NDK)
 *
 * Open the app again: Crashlytics sends the report on that launch. It shows under the debug
 * build's version (versionCode 1, versionName "…-debug") in the Crashlytics dashboard.
 * Needs app/google-services.json in the build; without it there is nothing to report to.
 */
class CrashTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            android.util.Log.w(TAG, "No Firebase config in this build (app/google-services.json): no crash reports.")
            return
        }
        FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(true)
        when (intent.getStringExtra("kind")) {
            "native" -> Process.sendSignal(Process.myPid(), SIGABRT)
            else -> throw TestCrash("Crashlytics test crash (debug build)")
        }
    }

    class TestCrash(message: String) : RuntimeException(message)

    private companion object {
        const val TAG = "CrashTest"
        const val SIGABRT = 6
    }
}
