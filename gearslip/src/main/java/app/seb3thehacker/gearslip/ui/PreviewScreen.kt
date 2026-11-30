package app.seb3thehacker.gearslip.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.seb3thehacker.gearslip.R
import app.seb3thehacker.gearslip.SessionStatus
import app.seb3thehacker.gearslip.car.CarEnvironment
import app.seb3thehacker.gearslip.surface.HeadunitSurfaces
import app.seb3thehacker.gearslip.surface.SurfaceCapability
import app.seb3thehacker.gearslip.surface.web.WebSurface

/**
 * A read-only look at what the session would render, opened from Home.
 *
 * The selection is collected from [HeadunitSurfaces.selection], which the registry publishes when
 * a session selects a surface and whenever a registration changes. The null-context read is only a
 * fallback: invoking the factory here would create or replace a renderer for a live session.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewScreen(onBack: () -> Unit) {
    val session by SessionStatus.state.collectAsStateWithLifecycle()
    val frame by CarEnvironment.frame.collectAsStateWithLifecycle()
    val observed by HeadunitSurfaces.selection.collectAsStateWithLifecycle()
    val selection = observed ?: HeadunitSurfaces.select(null)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.preview_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val ratio = if (frame.height > 0) frame.width.toFloat() / frame.height else 16f / 9f
            Surface(
                modifier = Modifier.fillMaxWidth().aspectRatio(ratio),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val selected = selection.surface
                    if (selected is WebSurface) {
                        // The same WebView the session drives: the preview shows real snapshot
                        // data and the command buttons, not a second, mock copy of the page.
                        AndroidView(factory = { selected.webView }, modifier = Modifier.fillMaxSize())
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                stringResource(R.string.preview_frame, frame.width, frame.height, frame.densityDpi),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(R.string.preview_note),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.preview_session, session.headline),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(session.detail, style = MaterialTheme.typography.bodyMedium)

            Text(
                stringResource(R.string.preview_surface),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val surface = selection.surface
            if (surface == null) {
                Text(stringResource(R.string.preview_no_surface), style = MaterialTheme.typography.bodyMedium)
            } else {
                SurfaceCard(surface.id, selection.trusted, surface.capabilities)
            }

            if (selection.others.isNotEmpty()) {
                Text(
                    stringResource(R.string.preview_extras),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                selection.others.forEach { extra ->
                    SurfaceCard(extra.id, extra.trusted, extra.surface.capabilities)
                }
            }
        }
    }
}

@Composable
private fun SurfaceCard(id: String, trusted: Boolean, capabilities: Set<SurfaceCapability>) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(id, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(if (trusted) R.string.preview_trusted else R.string.preview_untrusted),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.preview_capabilities, capabilityLabels(capabilities)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun capabilityLabel(capability: SurfaceCapability): String = stringResource(
    when (capability) {
        SurfaceCapability.PROVIDES_FRAMES -> R.string.preview_cap_frames
        SurfaceCapability.PROVIDES_PIXELS -> R.string.preview_cap_pixels
        SurfaceCapability.TOUCH -> R.string.preview_cap_touch
        SurfaceCapability.KEYS -> R.string.preview_cap_keys
    },
)

@Composable
private fun capabilityLabels(capabilities: Set<SurfaceCapability>): String {
    if (capabilities.isEmpty()) return stringResource(R.string.preview_cap_none)
    val labels = mutableListOf<String>()
    // A plain loop keeps each stringResource call inside the composable.
    for (capability in capabilities.sortedBy { it.name }) {
        labels.add(capabilityLabel(capability))
    }
    return labels.joinToString(", ")
}
