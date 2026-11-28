package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.CertProvider
import app.seb3thehacker.gearslip.GearslipRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stopped/detached attach decision is pure and the runner really consults it. */
class SurfaceAttachGateTest {

    @Test fun `nothing attaches after stop or detach`() {
        assertTrue(SurfaceDecisions.mayAttach(stopped = false, surfaceDetached = false))
        assertFalse(SurfaceDecisions.mayAttach(stopped = true, surfaceDetached = false))
        assertFalse(SurfaceDecisions.mayAttach(stopped = false, surfaceDetached = true))
        assertFalse(SurfaceDecisions.mayAttach(stopped = true, surfaceDetached = true))
    }

    @Test fun `the runner consults the gate before any attach`() {
        val surface = FakeSurface(setOf(SurfaceCapability.PROVIDES_FRAMES))
        val seen = mutableListOf<Pair<Boolean, Boolean>>()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = surface,
            attachGate = { stopped, detached ->
                seen += stopped to detached
                false // refuse: startVideoSource must stop at the pure decision
            },
        )
        try {
            invokeStart(runner)
            assertEquals(listOf(false to false), seen)
            assertEquals(0, surface.attaches)
        } finally {
            runner.stop()
        }
    }

    @Test fun `a stopped session is refused through the same gate`() {
        val surface = FakeSurface(setOf(SurfaceCapability.PROVIDES_FRAMES))
        val seen = mutableListOf<Pair<Boolean, Boolean>>()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = surface,
            attachGate = { stopped, detached ->
                seen += stopped to detached
                SurfaceDecisions.mayAttach(stopped, detached)
            },
        )
        try {
            GearslipRunner::class.java.getDeclaredField("stopped").apply {
                isAccessible = true
                setBoolean(runner, true)
            }
            invokeStart(runner)
            assertEquals(listOf(true to false), seen)
            assertEquals(0, surface.attaches)
        } finally {
            runner.stop()
        }
    }

    private fun invokeStart(runner: GearslipRunner) {
        GearslipRunner::class.java.getDeclaredMethod("startVideoSource")
            .apply { isAccessible = true }
            .invoke(runner)
    }

    private fun identity(): CertProvider.Identity = throw UnsupportedOperationException()
}
