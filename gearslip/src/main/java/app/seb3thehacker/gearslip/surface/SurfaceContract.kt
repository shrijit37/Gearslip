package app.seb3thehacker.gearslip.surface

/** Version of the `HeadunitSurface` contract this core implements. */
object SurfaceContract {
    const val CURRENT_VERSION = 1

    /** A renderer whose version differs cannot interpret our snapshot or commands safely. */
    fun accepts(version: Int): Boolean = version == CURRENT_VERSION
}
