package app.seb3thehacker.gearslip.car

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the car UI and the apps inside it can know about the world outside the UI.
 *
 * [darkOutside] is "is it dark out", for apps that want to adapt (a map, a web page).
 *
 * Where [darkOutside] comes from is deliberately swappable. Today it is a time-of-day guess.
 * The right source is the head unit's own night-mode sensor, which arrives on the AA sensor
 * channel once that exists; feed it in through [setSensorNight] and it takes over.
 */
object CarEnvironment {

    private val darkOutsideFlow = MutableStateFlow(false)

    /** The projected frame's real geometry, for anything that has to lay out against it. */
    data class Frame(val width: Int, val height: Int, val densityDpi: Int)

    private const val DEFAULT_WIDTH = 800
    private const val DEFAULT_HEIGHT = 480
    private const val DEFAULT_DENSITY = 160

    private val frameFlow = MutableStateFlow(Frame(DEFAULT_WIDTH, DEFAULT_HEIGHT, DEFAULT_DENSITY))
    val frame: StateFlow<Frame> = frameFlow

    /** The density the car reported; [frame] carries the one the car UI and its apps draw at. */
    private var carDensityDpi = 160

    val darkOutside: StateFlow<Boolean> = darkOutsideFlow

    private val vehicleFlow = MutableStateFlow("")
    private val insetsFlow = MutableStateFlow(app.seb3thehacker.gearslip.Insets.NONE)

    /** Name of the matched vehicle profile, for the connection info in car Settings. */
    val vehicle: StateFlow<String> = vehicleFlow

    /** How much of the video frame the car UI keeps clear, from the matched vehicle profile. */
    val insets: StateFlow<app.seb3thehacker.gearslip.Insets> = insetsFlow

    /** Live adjustment from car Settings; not persisted until saved to the vehicle profile. */
    @Synchronized fun setInsets(
        insets: app.seb3thehacker.gearslip.Insets,
        expectedGeneration: Long? = null,
    ): Boolean {
        if (!authorized(expectedGeneration)) return false
        insetsFlow.value = insets
        return true
    }

    @Synchronized fun setVehicle(
        name: String,
        insets: app.seb3thehacker.gearslip.Insets,
        expectedGeneration: Long? = null,
    ): Boolean {
        if (!authorized(expectedGeneration)) return false
        vehicleFlow.value = name
        insetsFlow.value = insets
        return true
    }

    @Volatile private var session: EnvironmentSessionState? = null

    /** Pins the session whose callbacks may publish environment values. */
    @Synchronized fun attach(session: EnvironmentSessionState) {
        this.session = session
        resetSessionValues()
        // The car's night signal is a property of the car, not of a session: keep it and publish
        // it again, since the runner suppresses a repeated sensor reading. refresh() is
        // synchronized, so a handler tick cannot interleave with this reset.
        refresh()
    }

    /** Closes [session] and resets its values; a stale detach cannot reset a newer session. */
    @Synchronized fun detach(session: EnvironmentSessionState) {
        if (this.session !== session) return
        session.close()
        this.session = null
        resetSessionValues()
        refresh()
    }

    /** Clears everything a session could write without a generation; one path for both edges. */
    private fun resetSessionValues() {
        insetsFlow.value = app.seb3thehacker.gearslip.Insets.NONE
        vehicleFlow.value = ""
        carDensityDpi = DEFAULT_DENSITY
        frameFlow.value = Frame(DEFAULT_WIDTH, DEFAULT_HEIGHT, CarSettings.effectiveDensity(DEFAULT_DENSITY))
    }

    /**
     * With no session attached, only preview/test writes (no generation) are allowed; a caller
     * presenting a generation must be refused instead of silently bypassing the gate.
     */
    private fun authorized(expectedGeneration: Long?): Boolean =
        session?.authorize(expectedGeneration) ?: (expectedGeneration == null)

    @Volatile private var sensorNight: Boolean? = null
    /** Set once the car UI starts; the cluster screen draws with it too. */
    var appContext: Context? = null
        private set
    private var running = false

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 60_000)
        }
    }

    /** For the AA sensor channel: null goes back to the time-of-day guess. */
    @Synchronized fun setSensorNight(night: Boolean?, expectedGeneration: Long? = null): Boolean {
        if (!authorized(expectedGeneration)) return false
        sensorNight = night
        refresh()
        return true
    }

    @Synchronized fun setDisplay(
        width: Int,
        height: Int,
        densityDpi: Int,
        expectedGeneration: Long? = null,
    ): Boolean {
        if (!authorized(expectedGeneration)) return false
        carDensityDpi = densityDpi
        val dpi = CarSettings.effectiveDensity(densityDpi)
        frameFlow.value = Frame(width, height, dpi)
        return true
    }

    /**
     * Takes up the density setting. It's read only as a session starts, so the display and the
     * apps on it can't disagree mid-drive; a session with no car behind it, the preview, asks here.
     */
    fun applyDensity() {
        frameFlow.value = frameFlow.value.copy(densityDpi = CarSettings.effectiveDensity(carDensityDpi))
    }

    fun start(context: Context) {
        if (running) return
        running = true
        appContext = context.applicationContext
        // Compute night synchronously: the posted tick is the periodic refresh, but a car can
        // bind its navigation app before the next main-loop pass (issue: day mode at night).
        refresh()
        handler.post(tick)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
    }

    /** Publishes night state under the same monitor the session transitions use. */
    @Synchronized fun refresh() {
        darkOutsideFlow.value = when (CarSettings.nightMode.value) {
            NightMode.DAY -> false
            NightMode.NIGHT -> true
            NightMode.AUTO -> sensorNight ?: guessNightFromClock()
        }
    }

    private fun guessNightFromClock(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= 20 || hour < 6
    }

}
