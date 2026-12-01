package cx.deco.android.features.call

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoProcessor
import org.webrtc.VideoSink
import org.webrtc.YuvHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** How much the camera's background is blurred (call.camera-preview: Sem desfoque, Leve, Forte). */
enum class Blur(val factor: Int) {
    None(1), Light(6), Strong(16);

    companion object {
        fun of(name: String?): Blur = entries.firstOrNull { it.name == name } ?: None
    }
}

/**
 * The camera's frames on their way to the call, with the background blurred: ML Kit's selfie
 * segmentation (on the device) tells the person from the room, and the room is drawn from a much
 * smaller copy of the frame (a cheap, strong blur). The frame is worked at 640 px at most on its
 * long side, upright: the call sends the camera at half of 720p anyway. With [Blur.None] the frames
 * pass as they are. One frame at a time: a frame that comes while one is being worked is dropped.
 */
class BlurProcessor : VideoProcessor {
    @Volatile var blur: Blur = Blur.None
    @Volatile private var sink: VideoSink? = null
    private val busy = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "deco-blur") }
    private var segmenter: Segmenter? = null

    override fun setSink(sink: VideoSink?) {
        this.sink = sink
    }

    override fun onCapturerStarted(success: Boolean) = Unit
    override fun onCapturerStopped() = Unit

    override fun onFrameCaptured(frame: VideoFrame) {
        val out = sink ?: return
        if (blur == Blur.None) return out.onFrame(frame)
        if (!busy.compareAndSet(false, true)) return
        frame.retain()
        worker.execute {
            try {
                val blurred = runCatching { process(frame, blur) }.getOrNull()
                if (blurred != null) {
                    out.onFrame(blurred)
                    blurred.release()
                } else {
                    out.onFrame(frame)
                }
            } finally {
                frame.release()
                busy.set(false)
            }
        }
    }

    fun release() {
        worker.execute {
            segmenter?.close()
            segmenter = null
        }
        worker.shutdown()
    }

    private fun process(frame: VideoFrame, blur: Blur): VideoFrame {
        val source = frame.buffer
        val (w, h) = fit(source.width, source.height, 640)
        val i420 = source.cropAndScale(0, 0, source.width, source.height, w, h).toI420() ?: error("no i420")
        val pixels = try {
            argb(i420)
        } finally {
            i420.release()
        }
        var bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        if (frame.rotation != 0) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, w, h, Matrix().apply { postRotate(frame.rotation.toFloat()) }, false)
        }
        val bw = bitmap.width
        val bh = bitmap.height
        val segmenter = segmenter ?: Segmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build(),
        ).also { segmenter = it }
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)))
        val confidence = mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val small = Bitmap.createScaledBitmap(bitmap, maxOf(1, bw / blur.factor), maxOf(1, bh / blur.factor), true)
        val background = Bitmap.createScaledBitmap(small, bw, bh, true)
        val fg = IntArray(bw * bh).also { bitmap.getPixels(it, 0, bw, 0, 0, bw, bh) }
        val bg = IntArray(bw * bh).also { background.getPixels(it, 0, bw, 0, 0, bw, bh) }
        composite(fg, bg, FloatArray(bw * bh).also { a ->
            if (mask.width == bw && mask.height == bh) confidence.get(a) else scaleMask(confidence, mask.width, mask.height, bw, bh, a)
        })
        val out = Bitmap.createBitmap(fg, bw, bh, Bitmap.Config.ARGB_8888)
        val rgba = ByteBuffer.allocateDirect(bw * bh * 4)
        out.copyPixelsToBuffer(rgba)
        rgba.rewind()
        val buffer = JavaI420Buffer.allocate(bw, bh)
        // Android's ARGB_8888 is R,G,B,A in memory: libyuv's "ABGR".
        YuvHelper.ABGRToI420(rgba, bw * 4, buffer.dataY, buffer.strideY, buffer.dataU, buffer.strideU, buffer.dataV, buffer.strideV, bw, bh)
        return VideoFrame(buffer, 0, frame.timestampNs)
    }

    companion object {
        /** The size of a frame at most [max] on its long side, even numbers (I420). */
        fun fit(width: Int, height: Int, max: Int): Pair<Int, Int> {
            val long = maxOf(width, height)
            if (long <= max) return (width / 2 * 2) to (height / 2 * 2)
            val scale = max.toDouble() / long
            return ((width * scale).toInt() / 2 * 2) to ((height * scale).toInt() / 2 * 2)
        }

        /** The person (mask near 1) from the sharp frame, the rest from the blurred one; [fg] is written in place. */
        fun composite(fg: IntArray, bg: IntArray, mask: FloatArray) {
            for (i in fg.indices) {
                val m = mask[i].coerceIn(0f, 1f)
                if (m >= 0.99f) continue
                val a = fg[i]
                val b = bg[i]
                if (m <= 0.01f) {
                    fg[i] = b
                    continue
                }
                val r = ((a shr 16 and 0xFF) * m + (b shr 16 and 0xFF) * (1 - m)).toInt()
                val g = ((a shr 8 and 0xFF) * m + (b shr 8 and 0xFF) * (1 - m)).toInt()
                val bl = ((a and 0xFF) * m + (b and 0xFF) * (1 - m)).toInt()
                fg[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }

        private fun scaleMask(src: java.nio.FloatBuffer, sw: Int, sh: Int, dw: Int, dh: Int, out: FloatArray) {
            for (y in 0 until dh) {
                val sy = y * sh / dh
                for (x in 0 until dw) out[y * dw + x] = src.get(sy * sw + x * sw / dw)
            }
        }

        /** An I420 frame as ARGB pixels (BT.601). */
        private fun argb(b: VideoFrame.I420Buffer): IntArray {
            val w = b.width
            val h = b.height
            val y = b.dataY
            val u = b.dataU
            val v = b.dataV
            val out = IntArray(w * h)
            for (row in 0 until h) {
                for (col in 0 until w) {
                    val yy = (y.get(row * b.strideY + col).toInt() and 0xFF) - 16
                    val uu = (u.get((row / 2) * b.strideU + col / 2).toInt() and 0xFF) - 128
                    val vv = (v.get((row / 2) * b.strideV + col / 2).toInt() and 0xFF) - 128
                    val c = 1.164f * yy
                    val r = (c + 1.596f * vv).toInt().coerceIn(0, 255)
                    val g = (c - 0.392f * uu - 0.813f * vv).toInt().coerceIn(0, 255)
                    val bl = (c + 2.017f * uu).toInt().coerceIn(0, 255)
                    out[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                }
            }
            return out
        }
    }
}
