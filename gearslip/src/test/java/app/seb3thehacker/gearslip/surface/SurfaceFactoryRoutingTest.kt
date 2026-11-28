package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.car.InMemoryContext
import app.seb3thehacker.gearslip.CertProvider
import app.seb3thehacker.gearslip.GearslipRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A factory-produced surface must be the one whose frame source the session starts. */
class SurfaceFactoryRoutingTest {

    @After fun reset() = HeadunitSurfaces.clear()

    private val spec = VideoSpec(800, 480, 30, 160, false)
    private val guard = SurfaceGuard { _, _ -> Unit }

    @Test fun `a trusted factory surface supplies its own source`() {
        val provided = FakeFrameSource()
        val produced = FakeSurface(setOf(SurfaceCapability.PROVIDES_FRAMES), provided)
        HeadunitSurfaces.install({ produced }, SurfaceTrust.TRUSTED)

        val selection = HeadunitSurfaces.select(InMemoryContext())
        assertSame(produced, selection.surface)
        assertTrue(selection.trusted)
        val fallback = FakeFrameSource()
        assertSame(
            provided,
            FrameSources.choose(selection, FakeContext(), spec, fallback, guard),
        )
        assertEquals(1, produced.attaches)
    }

    @Test fun `a factory surface without frame capability keeps the placeholder`() {
        val produced = FakeSurface(setOf(SurfaceCapability.TOUCH))
        HeadunitSurfaces.install({ produced }, SurfaceTrust.TRUSTED)
        val selection = HeadunitSurfaces.select(InMemoryContext())

        val fallback = FakeFrameSource()
        assertSame(fallback, FrameSources.choose(selection, FakeContext(), spec, fallback, guard))
        assertEquals(1, produced.attaches) // the surface is still attached once
    }

    @Test fun `a refused factory version routes to the placeholder`() {
        val base = FakeSurface(emptySet())
        val wrong = object : HeadunitSurface by base {
            override val version = 99
        }
        HeadunitSurfaces.install({ wrong }, SurfaceTrust.TRUSTED)
        val selection = HeadunitSurfaces.select(InMemoryContext())

        assertTrue(selection.surface == null)
        assertEquals(false, selection.trusted)
        val fallback = FakeFrameSource()
        assertSame(fallback, FrameSources.choose(selection, FakeContext(), spec, fallback, guard))
        assertEquals(0, base.attaches)
    }

    @Test fun `a runner created from a real selection keeps its pinned generation and trust`() {
        val produced = FakeSurface(setOf(SurfaceCapability.PROVIDES_FRAMES))
        HeadunitSurfaces.install({ produced }, SurfaceTrust.TRUSTED)
        val selection = HeadunitSurfaces.select(InMemoryContext())
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = selection.surface,
            selection = selection,
        )
        try {
            val pinned = GearslipRunner::class.java.getDeclaredField("pinnedGeneration").apply {
                isAccessible = true
            }.get(runner) as Long
            val trusted = GearslipRunner::class.java.getDeclaredField("trustedSurface").apply {
                isAccessible = true
            }.get(runner) as Boolean
            assertEquals(selection.generation, pinned)
            assertEquals(selection.trusted, trusted)
        } finally {
            runner.stop()
        }
    }

    private fun identity(): CertProvider.Identity = throw UnsupportedOperationException()
}
