package cx.deco.android.features.car

import android.annotation.SuppressLint
import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator
import cx.deco.android.BuildConfig

/**
 * car.app: deco.chat's Android Auto app, a templated MESSAGING app (labs: Play takes it on internal and
 * closed testing only). Declared in `src/car/AndroidManifest.xml`, merged only while the build flag
 * `decoCarApp` is on (app/build.gradle.kts; README › Android Auto).
 *
 * Hosts: a release build answers only the known Android Auto hosts (the library's allowlist, signed
 * by Google); a debug build any host, so the Desktop Head Unit works.
 */
class DecoCarAppService : CarAppService() {
    // The library's allowlist is what Google's docs tell apps to use, though lint calls it private.
    @SuppressLint("PrivateResource")
    override fun createHostValidator(): HostValidator =
        if (BuildConfig.DEBUG) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()
        }

    override fun onCreateSession(sessionInfo: SessionInfo): Session = DecoCarSession()
}

class DecoCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = CarHomeScreen(carContext)
}
