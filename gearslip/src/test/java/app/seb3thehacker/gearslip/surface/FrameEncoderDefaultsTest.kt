package app.seb3thehacker.gearslip.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared encoder contract stays testable without a MediaCodec. */
class FrameEncoderDefaultsTest {

    @Test fun `levels grow with macroblocks per second`() {
        assertEquals(FrameEncoderDefaults.Level.L31, FrameEncoderDefaults.levelFor(800, 480, 30))
        assertEquals(FrameEncoderDefaults.Level.L42, FrameEncoderDefaults.levelFor(3840, 2160, 60))
        val levels = FrameEncoderDefaults.Level.entries
        assertTrue(levels.zipWithNext().all { (a, b) -> a.macroblocksPerSecond < b.macroblocksPerSecond })
    }

    @Test fun `bitrate scales with pixels and frame rate but stays within the level`() {
        val level = FrameEncoderDefaults.levelFor(800, 480, 30)
        val base = FrameEncoderDefaults.defaultBitRate(800, 480, 30, level)
        assertEquals(8_000_000, base)
        val highFps = FrameEncoderDefaults.defaultBitRate(800, 480, 60, level)
        assertEquals((base * 1.5).toInt(), highFps)
        val huge = FrameEncoderDefaults.defaultBitRate(3840, 2160, 60, FrameEncoderDefaults.Level.L42)
        assertTrue(huge <= FrameEncoderDefaults.MAX_BIT_RATE)
        assertTrue(huge <= FrameEncoderDefaults.Level.L42.maxBitRate)
    }

    @Test fun `wireless never exceeds the shared link budget`() {
        val base = FrameEncoderDefaults.defaultBitRate(1920, 1080, 30, FrameEncoderDefaults.levelFor(1920, 1080, 30))
        val wireless = FrameEncoderDefaults.wirelessBitRate(base)
        assertTrue(wireless < base)
        assertTrue(wireless <= FrameEncoderDefaults.WIRELESS_MAX_BIT_RATE)
    }
}
