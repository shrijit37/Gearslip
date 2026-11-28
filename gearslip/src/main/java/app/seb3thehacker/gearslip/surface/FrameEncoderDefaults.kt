package app.seb3thehacker.gearslip.surface

import android.media.MediaCodecInfo

/**
 * Pure encoder defaults shared by the generated placeholder and the pixel frame source.
 *
 * The head unit negotiated H.264 Baseline, so every source pins that profile and chooses the
 * smallest level that fits the negotiated size and frame rate. Keeping the arithmetic here lets a
 * JVM test check the bitrate/level contract without a MediaCodec.
 */
object FrameEncoderDefaults {

    const val MIME = "video/avc"
    const val TIMEOUT_US = 10_000L

    /** H.264 levels a car screen can need, smallest first: macroblocks/s and Baseline bitrate. */
    enum class Level(val label: String, val codecLevel: Int, val macroblocksPerSecond: Int, val maxBitRate: Int) {
        L31("3.1", MediaCodecInfo.CodecProfileLevel.AVCLevel31, 108_000, 14_000_000),
        L32("3.2", MediaCodecInfo.CodecProfileLevel.AVCLevel32, 216_000, 20_000_000),
        L4("4", MediaCodecInfo.CodecProfileLevel.AVCLevel4, 245_760, 20_000_000),
        L42("4.2", MediaCodecInfo.CodecProfileLevel.AVCLevel42, 522_240, 50_000_000),
    }

    fun levelFor(width: Int, height: Int, frameRate: Int): Level {
        val perSecond = ((width + 15) / 16) * ((height + 15) / 16) * frameRate
        return Level.entries.firstOrNull { perSecond <= it.macroblocksPerSecond } ?: Level.L42
    }

    /** 800x480@30 gets 8 Mbps; bitrate grows with pixels^0.75 and 60fps gets 1.5x. */
    fun defaultBitRate(width: Int, height: Int, frameRate: Int, level: Level): Int {
        val size = Math.pow(width.toDouble() * height / BASE_PIXELS, 0.75)
        val rate = if (frameRate > 30) 1.5 else 1.0
        return (BASE_BIT_RATE * size * rate).toInt().coerceAtMost(minOf(level.maxBitRate, MAX_BIT_RATE))
    }

    /** Wi-Fi is shared and noisy; the sound rides the same link behind the video. */
    fun wirelessBitRate(bitRate: Int): Int = (bitRate * WIRELESS_SHARE).toInt().coerceAtMost(WIRELESS_MAX_BIT_RATE)

    const val BASE_BIT_RATE = 8_000_000.0
    const val BASE_PIXELS = 800.0 * 480
    const val MAX_BIT_RATE = 25_000_000
    const val WIRELESS_SHARE = 0.35
    const val WIRELESS_MAX_BIT_RATE = 8_000_000
    const val I_FRAME_INTERVAL_S = 5
}
