package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.CertProvider
import app.seb3thehacker.gearslip.car.CarKeys
import app.seb3thehacker.gearslip.GearslipRunner
import app.seb3thehacker.gearslip.Protobuf
import app.seb3thehacker.gearslip.car.InMemoryContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Additional registered surfaces receive focus, input and detach alongside the primary one. */
class SurfaceMultiRoutingTest {

    @After fun reset() = HeadunitSurfaces.clear()

    private fun pair(): Pair<FakeSurface, FakeSurface> {
        val first = FakeSurface(setOf(SurfaceCapability.TOUCH, SurfaceCapability.KEYS))
        val second = FakeSurface(setOf(SurfaceCapability.TOUCH, SurfaceCapability.KEYS))
        HeadunitSurfaces.installSurface("primary", first, SurfaceTrust.TRUSTED)
        HeadunitSurfaces.installSurface("secondary", second, SurfaceTrust.TRUSTED)
        return first to second
    }

    private fun runner(first: FakeSurface, second: FakeSurface): GearslipRunner {
        val selection = HeadunitSurfaces.select(InMemoryContext())
        return GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = selection.surface,
            selectionGeneration = selection.generation,
            selectionTrusted = selection.trusted,
            otherSurfaces = selection.others,
        )
    }

    @Test fun `selection carries every surface with one generation`() {
        val (first, second) = pair()
        val before = HeadunitSurfaces.generation()
        val selection = HeadunitSurfaces.select(InMemoryContext())
        assertEquals(before, selection.generation)
        assertEquals(listOf("primary", "secondary"), selection.others.map { it.id })
        assertTrue(selection.others.all { it.generation == selection.generation && it.trusted })
        HeadunitSurfaces.clear("primary")
        assertTrue(HeadunitSurfaces.select(InMemoryContext()).surface == null)
        HeadunitSurfaces.installSurface(first, SurfaceTrust.TRUSTED)
        assertEquals(1, HeadunitSurfaces.select(InMemoryContext()).others.size)
        assertEquals(second.id, HeadunitSurfaces.select(InMemoryContext()).others.first().surface.id)
    }

    @Test fun `focus touch keys and rotation reach both surfaces`() {
        val (first, second) = pair()
        val runner = runner(first, second)
        val pointer = Protobuf.bytesField(
            1, Protobuf.varintField(1, 100) + Protobuf.varintField(2, 200) + Protobuf.varintField(3, 0),
        )
        val touch = Protobuf.varintField(1, 1000) + Protobuf.bytesField(3, pointer + Protobuf.varintField(3, 0))
        val key = Protobuf.bytesField(1, Protobuf.varintField(1, 21) + Protobuf.varintField(2, 1))
        val knob = Protobuf.bytesField(1, Protobuf.varintField(1, 65536) + Protobuf.varintField(2, (-1).toLong()))
        try {
            invoke(runner, "onInputReport", touch)
            invoke(runner, "onKeyEvent", key)
            invoke(runner, "onRelativeEvent", knob)
            invoke(runner, "onVideoFocus", 1)
            for (surface in listOf(first, second)) {
                assertEquals(1, surface.touches.size)
                assertEquals(1, surface.keys.size)
                assertEquals(1, surface.rotations.size)
                assertEquals(true, surface.focus)
            }
        } finally {
            runner.stop()
        }
        assertEquals(1, first.detaches)
        assertEquals(1, second.detaches)
    }

    @Test fun `one failing detach does not skip later surfaces`() {
        val first = FakeSurface(emptySet()).apply { failDetach = true }
        val second = FakeSurface(emptySet())
        val generation = HeadunitSurfaces.generation()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = first,
            selectionGeneration = generation,
            selectionTrusted = true,
            otherSurfaces = listOf(SurfaceRegistration("second", second, true, generation)),
        )
        runner.stop()
        assertEquals(0, first.detaches) // the failure was contained by SurfaceGuard
        assertEquals(1, second.detaches)
    }

    @Test fun `a failed detach is retried without detaching healthy peers twice`() {
        val first = FakeSurface(emptySet()).apply { failDetach = true }
        val second = FakeSurface(emptySet())
        val generation = HeadunitSurfaces.generation()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = first,
            selectionGeneration = generation,
            selectionTrusted = true,
            otherSurfaces = listOf(SurfaceRegistration("second", second, true, generation)),
        )
        runner.stop()
        runner.stop()
        assertEquals(0, first.detaches)
        assertEquals(1, second.detaches)
    }

    @Test fun `a trusted second surface can suppress core key handling`() = runBlocking {
        val primary = FakeSurface(setOf(SurfaceCapability.KEYS)) // untrusted primary
        val second = FakeSurface(setOf(SurfaceCapability.KEYS)).apply { consumeKeys = true }
        val generation = HeadunitSurfaces.generation()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = primary,
            selectionGeneration = generation,
            selectionTrusted = false,
            otherSurfaces = listOf(SurfaceRegistration("second", second, true, generation)),
        )
        val seen = mutableListOf<CarKeys.ScreenKey>()
        val collector = launch { CarKeys.screenKeys.collect { seen += it } }
        try {
            yield()
            invoke(runner, "onKeyEvent", Protobuf.bytesField(1, Protobuf.varintField(1, 4) + Protobuf.varintField(2, 1)))
            delay(50)
            assertEquals(1, primary.keys.size)
            assertEquals(1, second.keys.size)
            assertEquals(0, seen.size)
        } finally {
            collector.cancel()
            runner.stop()
        }
    }

    @Test fun `a primary consume does not starve the second surface of keys`() {
        val (first, second) = pair()
        first.consumeKeys = true
        val runner = runner(first, second)
        val key = Protobuf.bytesField(1, Protobuf.varintField(1, 21) + Protobuf.varintField(2, 1))
        try {
            invoke(runner, "onKeyEvent", key)
            assertEquals(1, first.keys.size)
            assertEquals(1, second.keys.size)
        } finally {
            runner.stop()
        }
    }

    @Test fun `additional surfaces are attached and their sources discarded`() {
        val extraSource = FakeFrameSource()
        val first = FakeSurface(emptySet())
        val second = FakeSurface(setOf(SurfaceCapability.PROVIDES_FRAMES), extraSource)
        val generation = HeadunitSurfaces.generation()
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = first,
            selectionGeneration = generation,
            selectionTrusted = true,
            otherSurfaces = listOf(SurfaceRegistration("second", second, true, generation)),
        )
        try {
            GearslipRunner::class.java.getDeclaredMethod(
                "attachAdditionalSurfaces", VideoSpec::class.java,
            ).apply { isAccessible = true }.invoke(runner, VideoSpec(800, 480, 30, 160, false))
            assertEquals(1, second.attaches)
            assertEquals(0, extraSource.starts)
            assertEquals(1, extraSource.stops) // discarded source was stopped, not left running
            assertEquals(0, first.attaches) // the primary is attached by FrameSources.choose
        } finally {
            runner.stop()
        }
    }

    @Test fun `duplicate registrations are refused`() {
        val surface = FakeSurface(emptySet())
        assertTrue(HeadunitSurfaces.installSurface("one", surface, SurfaceTrust.TRUSTED))
        assertFalse(HeadunitSurfaces.installSurface("two", surface, SurfaceTrust.TRUSTED))
        assertFalse(HeadunitSurfaces.installSurface("one", FakeSurface(emptySet()), SurfaceTrust.TRUSTED))
        assertEquals(1, HeadunitSurfaces.select(InMemoryContext()).others.size)
    }

    @Test fun `a stale additional surface is not routed`() {
        val (first, second) = pair()
        val generation = HeadunitSurfaces.generation()
        val stale = SurfaceRegistration("old", FakeSurface(setOf(SurfaceCapability.TOUCH)), true, generation - 1)
        val selection = HeadunitSurfaces.select(InMemoryContext())
        val runner = GearslipRunner(
            ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), ::identity,
            surface = selection.surface,
            selectionGeneration = selection.generation,
            selectionTrusted = selection.trusted,
            otherSurfaces = selection.others + stale,
        )
        val old = stale.surface as FakeSurface
        try {
            invoke(runner, "onVideoFocus", 1)
            assertEquals(null, old.focus) // stale registrations were filtered at construction
        } finally {
            runner.stop()
        }
        assertEquals(0, old.detaches)
    }

    private fun invoke(runner: GearslipRunner, name: String, body: ByteArray) {
        GearslipRunner::class.java.getDeclaredMethod(name, ByteArray::class.java)
            .apply { isAccessible = true }
            .invoke(runner, body)
    }

    private fun invoke(runner: GearslipRunner, name: String, arg: Int) {
        GearslipRunner::class.java.getDeclaredMethod(name, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(runner, arg)
    }

    private fun identity(): CertProvider.Identity = throw UnsupportedOperationException()
}
