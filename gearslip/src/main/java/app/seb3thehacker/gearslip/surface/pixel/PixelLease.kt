package app.seb3thehacker.gearslip.surface.pixel

import android.view.Surface
import app.seb3thehacker.gearslip.surface.VideoSpec

/**
 * A surface supplied by a pixel-mode renderer for the core to lend to hosted car apps.
 *
 * The `surface/pixel/` package is the surface-layer boundary allowed to name
 * `android.view.Surface`: it is not a UI hierarchy type, and the car-app host needs the same lease
 * for templated navigation apps. This lease is the Surface lent to hosted apps; the encoder's
 * input Surface belongs to [SurfaceFrameSource]. A renderer can use that source to have its pixels
 * encoded for the car's video channel while the core owns bitrate and keyframe policy.
 */
data class PixelLease(
    val surface: Surface,
    val width: Int,
    val height: Int,
    val densityDpi: Int,
)

/** Supplies a pixel lease for one session. The placeholder returns null. */
interface PixelLeaseProvider {
    fun acquire(spec: VideoSpec): PixelLease?
    fun release(lease: PixelLease)
}
