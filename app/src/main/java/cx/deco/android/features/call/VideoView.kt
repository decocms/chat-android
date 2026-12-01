package cx.deco.android.features.call

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * A camera or a screen on the stage. [fit]: the whole picture with bars (a screen, text must not be
 * cut); else it fills its tile (a face). [overlay]: drawn over another video (a thumbnail on a screen).
 */
@Composable
fun VideoView(video: CallVideo, modifier: Modifier = Modifier, fit: Boolean = false, mirror: Boolean? = null, overlay: Boolean = false) {
    val webrtc = video as? WebRtcVideo ?: return
    key(webrtc.track) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                SurfaceViewRenderer(context).apply {
                    init(WebRtcMedia.egl.eglBaseContext, null)
                    setEnableHardwareScaler(true)
                    if (overlay) setZOrderMediaOverlay(true)
                    runCatching { webrtc.track.addSink(this) }
                }
            },
            update = { view ->
                view.setScalingType(if (fit) RendererCommon.ScalingType.SCALE_ASPECT_FIT else RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                view.setMirror(mirror ?: webrtc.mirror)
            },
            onRelease = { view ->
                runCatching { webrtc.track.removeSink(view) }
                view.release()
            },
        )
    }
}
