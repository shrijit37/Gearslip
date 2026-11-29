package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.car.InMemoryContext
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's preview reads the published selection instead of invoking the factory itself. */
class SurfaceSelectionFlowTest {

    @After fun reset() = HeadunitSurfaces.clear()

    @Test fun `a factory-produced surface is published for phone readers`() {
        val produced = FakeSurface(setOf(SurfaceCapability.TOUCH))
        HeadunitSurfaces.install({ produced }, SurfaceTrust.TRUSTED)
        assertNull(HeadunitSurfaces.selection.value?.surface)

        val selected = HeadunitSurfaces.select(InMemoryContext())

        assertSame(produced, selected.surface)
        assertSame(produced, HeadunitSurfaces.selection.value?.surface)
        assertTrue(HeadunitSurfaces.selection.value?.trusted == true)
    }

    @Test fun `extra registrations are published as they change`() {
        val extra = FakeSurface(emptySet())
        assertTrue(HeadunitSurfaces.installSurface("extra", extra, SurfaceTrust.UNTRUSTED))
        val registered = HeadunitSurfaces.selection.value?.others?.single()
        assertSame(extra, registered?.surface)
        assertTrue(registered?.trusted == false)

        HeadunitSurfaces.clear("extra")
        assertTrue(HeadunitSurfaces.selection.value?.others.isNullOrEmpty())
    }
}
