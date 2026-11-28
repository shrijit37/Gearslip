package app.seb3thehacker.gearslip.surface

/** Pure decisions about which renderer capabilities may affect core state. */
object SurfaceDecisions {
    /**
     * Nothing may be attached once the session has been stopped or its surface torn down. The
     * runner checks this both at the entry of startVideoSource and again under surfaceLock.
     */
    fun mayAttach(stopped: Boolean, surfaceDetached: Boolean): Boolean = !stopped && !surfaceDetached

    /**
     * Lending a Surface to a hosted car app is a privileged act: only a trusted, current renderer
     * that explicitly declares [SurfaceCapability.PROVIDES_PIXELS] may do it.
     */
    fun mayLendPixels(
        trusted: Boolean,
        stale: Boolean,
        capabilities: Set<SurfaceCapability>,
    ): Boolean = trusted && !stale && SurfaceCapability.PROVIDES_PIXELS in capabilities
}
