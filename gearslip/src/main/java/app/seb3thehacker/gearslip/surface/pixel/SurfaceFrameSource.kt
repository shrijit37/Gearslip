package app.seb3thehacker.gearslip.surface.pixel

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.view.Surface
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.surface.FrameEncoderDefaults
import app.seb3thehacker.gearslip.surface.FrameOutput
import app.seb3thehacker.gearslip.surface.FrameSource
import app.seb3thehacker.gearslip.surface.VideoSpec

/**
 * An encoder-backed [FrameSource] for a renderer that draws pixels instead of producing H.264.
 *
 * The core owns the codec and the bitrate policy: [onSurfaceReady] is handed the encoder's input
 * surface as soon as the codec starts, and everything the renderer draws into it is encoded and
 * delivered to [FrameOutput]. The renderer never sees the transport, and no view type is added to
 * the plug-in contract. With no pixel renderer installed the session keeps using the placeholder.
 *
 * Frame pacing is driven by the producer: a surface buffer is encoded when the renderer draws into
 * it, so the core does not submit frames on a timer. Measuring that pacing on a device is still a
 * release gate (see docs/PLUGIN_MIGRATION.md); the JVM suite can only check the encoder defaults.
 */
class SurfaceFrameSource(
    private val spec: VideoSpec,
    private val onSurfaceReady: (Surface) -> Unit,
) : FrameSource {
    private val log = GearslipLog.tagged("VIDEO")

    @Volatile override var bitRate: Int = 0
        private set
    override var fullBitRate: Int = 0
        private set

    /** The codec's input surface; only valid between [start] and [stop]. */
    @Volatile var inputSurface: Surface? = null
        private set

    @Volatile private var running = false
    private var codec: MediaCodec? = null
    private var worker: Thread? = null

    override fun start(output: FrameOutput) {
        val level = FrameEncoderDefaults.levelFor(spec.width, spec.height, spec.frameRate)
        val negotiated = FrameEncoderDefaults.defaultBitRate(spec.width, spec.height, spec.frameRate, level)
        val starting = if (spec.wireless) FrameEncoderDefaults.wirelessBitRate(negotiated) else negotiated
        fullBitRate = starting
        bitRate = starting

        fun format(tuned: Boolean) = MediaFormat.createVideoFormat(
            FrameEncoderDefaults.MIME, spec.width, spec.height,
        ).apply {
            // Surface input: the codec owns the buffers, the renderer only draws into them.
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, starting)
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, FrameEncoderDefaults.I_FRAME_INTERVAL_S)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, level.codecLevel)
            if (tuned) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_LATENCY, 1)
            }
        }

        var encoder = MediaCodec.createEncoderByType(FrameEncoderDefaults.MIME)
        var surface: Surface? = null
        try {
            try {
                encoder.configure(format(tuned = true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e: Exception) {
                log.w("encoder refused the tuned surface format (${e.message}) - using the plain one")
                encoder.release()
                encoder = MediaCodec.createEncoderByType(FrameEncoderDefaults.MIME)
                encoder.configure(format(tuned = false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            // On any later failure the codec and its surface are still only local here; release
            // both before the exception reaches the guard, which cannot reach them through stop().
            surface = encoder.createInputSurface()
            encoder.start()
        } catch (e: Exception) {
            runCatching { surface?.release() }
            runCatching { encoder.release() }
            throw e
        }
        codec = encoder
        inputSurface = surface!!
        running = true
        log.i("surface encoder started: ${spec.width}x${spec.height} @ ${spec.frameRate}fps, " +
            "${starting / 1000} kbps${if (spec.wireless) " (wireless)" else ""}, H.264 Baseline level ${level.label}")

        try {
            onSurfaceReady(surface!!)
        } catch (e: Exception) {
            // A producer that never received the surface would leave a healthy-looking encoder
            // that emits no frames. Release it and rethrow so the session guard sees the failure.
            runCatching { surface!!.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            codec = null
            inputSurface = null
            running = false
            throw e
        }
        worker = Thread {
            runCatching { pump(encoder, output) }
                .onFailure { if (running) log.e("surface encoder loop failed", it) }
        }.apply { name = "gearslip-pixel-encoder"; start() }
    }

    /** Forces the next frame from the surface to be a keyframe after a dropped frame. */
    override fun requestSyncFrame() {
        runCatching {
            codec?.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }.onFailure { log.w("requestSyncFrame failed: ${it.message}") }
    }

    /** Changes the bitrate in place; the ceiling is what the encoder started with. */
    override fun applyBitRate(bps: Int) {
        val target = bps.coerceIn(fullBitRate / 4, fullBitRate)
        if (target == bitRate) return
        runCatching {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, target) })
            bitRate = target
        }.onFailure { log.w("setBitRate failed: ${it.message}") }
    }

    override fun stop() {
        running = false
        try {
            worker?.join(1_000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { inputSurface?.release() }
        codec = null
        inputSurface = null
        worker = null
    }

    /** Only output buffers are dequeued: input is produced by the renderer's draws. */
    private fun pump(encoder: MediaCodec, output: FrameOutput) {
        val info = MediaCodec.BufferInfo()
        while (running) {
            var index = encoder.dequeueOutputBuffer(info, FrameEncoderDefaults.TIMEOUT_US)
            while (index >= 0) {
                val buffer = encoder.getOutputBuffer(index)
                if (buffer != null && info.size > 0) {
                    val data = ByteArray(info.size)
                    buffer.position(info.offset)
                    buffer.get(data)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        output.onCodecConfig(data)
                    } else {
                        output.onFrame(
                            data,
                            info.presentationTimeUs,
                            info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0,
                        )
                    }
                }
                encoder.releaseOutputBuffer(index, false)
                index = encoder.dequeueOutputBuffer(info, 0)
            }
        }
    }
}
