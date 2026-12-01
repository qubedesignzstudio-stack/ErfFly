package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.survey.AerialLayerMode
import com.example.survey.AerialTileManager
import com.example.survey.ErfGeometry
import com.example.survey.TileCoord
import com.example.ui.SurveyDraftState
import com.example.ui.components.ErfMapCanvas
import java.util.Locale

@Composable
fun AerialViewScreen(
    draft: SurveyDraftState,
    tileManager: AerialTileManager,
    onLayerModeChanged: (AerialLayerMode) -> Unit,
    onToggleOverlay: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onUpdateMeta: (String, String, String) -> Unit,
    onRequestTiles: (List<TileCoord>) -> Unit,
    onSaveErf: () -> Unit,
    onShareAerialPng: () -> Unit,
    onEditPins: () -> Unit,
) {
    var viewportSize by remember { mutableStateOf(IntSize(900, 720)) }
    var aerialCenterLat by remember(draft.pins) { mutableDoubleStateOf(draft.metrics.centroidLat) }
    var aerialCenterLon by remember(draft.pins) { mutableDoubleStateOf(draft.metrics.centroidLon) }
    var aerialZoom by remember(draft.pins) { mutableDoubleStateOf(18.5) }

    fun fitToParcel() {
        val (cLat, cLon, bestZoom) = ErfGeometry.fitCenterAndZoom(
            pins = draft.pins,
            viewportWidthPx = viewportSize.width.toFloat().coerceAtLeast(400f),
            viewportHeightPx = viewportSize.height.toFloat().coerceAtLeast(360f),
            paddingRatio = 0.68f,
        )
        aerialCenterLat = cLat
        aerialCenterLon = cLon
        aerialZoom = bestZoom
    }

    LaunchedEffect(draft.pins, viewportSize) {
        if (draft.pins.isNotEmpty() && viewportSize.width > 0 && viewportSize.height > 0) {
            fitToParcel()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 840.dp

        if (isWideLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AerialViewportPanel(
                        draft = draft,
                        tileManager = tileManager,
                        centerLat = aerialCenterLat,
                        centerLon = aerialCenterLon,
                        zoom = aerialZoom,
                        onViewportChanged = { lat, lon, z ->
                            aerialCenterLat = lat
                            aerialCenterLon = lon
                            aerialZoom = z
                        },
                        onSizeMeasured = { viewportSize = it },
                        onFitParcel = { fitToParcel() },
                        onRequestTiles = onRequestTiles,
                        onLayerModeChanged = onLayerModeChanged,
                        onToggleOverlay = onToggleOverlay,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AerialDetailsPanel(
                        draft = draft,
                        onUpdateMeta = onUpdateMeta,
                        onSaveErf = onSaveErf,
                        onShareAerialPng = onShareAerialPng,
                        onEditPins = onEditPins,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AerialViewportPanel(
                    draft = draft,
                    tileManager = tileManager,
                    centerLat = aerialCenterLat,
                    centerLon = aerialCenterLon,
                    zoom = aerialZoom,
                    onViewportChanged = { lat, lon, z ->
                        aerialCenterLat = lat
                        aerialCenterLon = lon
                        aerialZoom = z
                    },
                    onSizeMeasured = { viewportSize = it },
                    onFitParcel = { fitToParcel() },
                    onRequestTiles = onRequestTiles,
                    onLayerModeChanged = onLayerModeChanged,
                    onToggleOverlay = onToggleOverlay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                )

                AerialDetailsPanel(
                    draft = draft,
                    onUpdateMeta = onUpdateMeta,
                    onSaveErf = onSaveErf,
                    onShareAerialPng = onShareAerialPng,
                    onEditPins = onEditPins,
                )
            }
        }
    }
}

@Composable
private fun AerialViewportPanel(
    draft: SurveyDraftState,
    tileManager: AerialTileManager,
    centerLat: Double,
    centerLon: Double,
    zoom: Double,
    onViewportChanged: (Double, Double, Double) -> Unit,
    onSizeMeasured: (IntSize) -> Unit,
    onFitParcel: () -> Unit,
    onRequestTiles: (List<TileCoord>) -> Unit,
    onLayerModeChanged: (AerialLayerMode) -> Unit,
    onToggleOverlay: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Layer Mode Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AerialLayerMode.entries.forEach { mode ->
                FilterChip(
                    selected = draft.aerialLayerMode == mode,
                    onClick = { onLayerModeChanged(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("aerial_mode_${mode.name.lowercase()}"),
                )
            }
        }

        // Aerial Canvas
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(22.dp))
                .onSizeChanged(onSizeMeasured),
        ) {
            ErfMapCanvas(
                pins = draft.pins,
                metrics = draft.metrics,
                centerLat = centerLat,
                centerLon = centerLon,
                zoomLevel = zoom,
                layerMode = draft.aerialLayerMode,
                useSatelliteTiles = draft.aerialLayerMode == AerialLayerMode.SATELLITE,
                tileManager = tileManager,
                tileRevision = draft.tileRevision,
                onRequestMissingTiles = onRequestTiles,
                showCrosshair = false,
                showEdgeLengths = draft.showEdgeLengths,
                showBearings = draft.showBearings,
                showAngles = draft.showAngles,
                showCoordinates = draft.showCoordinates,
                showNorthAndScale = true,
                showCentroidBadge = true,
                isInteractive = true,
                allowTapToPlacePin = false,
                onViewportChanged = onViewportChanged,
                modifier = Modifier.fillMaxSize(),
            )

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
            ) {
                Text(
                    text = "AERIAL VIEW • ${draft.pins.size} PINS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            FilledTonalIconButton(
                onClick = onFitParcel,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("fit_aerial_view_button"),
            ) {
                Icon(Icons.Default.CenterFocusStrong, contentDescription = "Fit ERF to aerial frame")
            }
        }

        // Annotation Overlay Toggles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = draft.showEdgeLengths,
                onClick = { onToggleOverlay(!draft.showEdgeLengths, null, null, null) },
                label = { Text("Lengths (m)") },
            )
            FilterChip(
                selected = draft.showBearings,
                onClick = { onToggleOverlay(null, !draft.showBearings, null, null) },
                label = { Text("Bearings") },
            )
            FilterChip(
                selected = draft.showAngles,
                onClick = { onToggleOverlay(null, null, !draft.showAngles, null) },
                label = { Text("Angles") },
            )
            FilterChip(
                selected = draft.showCoordinates,
                onClick = { onToggleOverlay(null, null, null, !draft.showCoordinates) },
                label = { Text("GPS Coords") },
            )
        }
    }
}

@Composable
private fun AerialDetailsPanel(
    draft: SurveyDraftState,
    onUpdateMeta: (String, String, String) -> Unit,
    onSaveErf: () -> Unit,
    onShareAerialPng: () -> Unit,
    onEditPins: () -> Unit,
) {
    // Primary Actions Row
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onSaveErf,
            enabled = !draft.isSaving,
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag("save_erf_button"),
        ) {
            if (draft.isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.action_save_erf))
        }

        FilledTonalButton(
            onClick = onShareAerialPng,
            enabled = !draft.isExporting,
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag("share_aerial_png_button"),
        ) {
            if (draft.isExporting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.action_export_aerial))
        }
    }

    OutlinedButton(
        onClick = onEditPins,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("edit_pins_from_aerial_button"),
    ) {
        Icon(Icons.Default.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Adjust Boundary Pins on Map")
    }

    // Measurement Summary Card
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "ERF Size & Dimensions",
                style = MaterialTheme.typography.titleLarge,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricTile(
                    label = "TOTAL AREA",
                    value = ErfGeometry.formatAreaSqMeters(draft.metrics.areaSqMeters),
                    subValue = ErfGeometry.formatHectares(draft.metrics.areaHectares),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "PERIMETER",
                    value = ErfGeometry.formatDistance(draft.metrics.perimeterMeters),
                    subValue = String.format(Locale.US, "%,.0f sq ft", draft.metrics.areaSqFeet),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricTile(
                    label = "BOUNDING SPAN",
                    value = "${String.format(Locale.US, "%.1f", draft.metrics.widthMeters)} × ${String.format(Locale.US, "%.1f", draft.metrics.depthMeters)} m",
                    subValue = String.format(Locale.US, "%.3f acres", draft.metrics.areaAcres),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "CENTROID GPS",
                    value = String.format(Locale.US, "%.4f", draft.metrics.centroidLat),
                    subValue = String.format(Locale.US, "%.4f", draft.metrics.centroidLon),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    // Editable ERF Title Block
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "ERF Title Block",
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = draft.erfNumber,
                onValueChange = { onUpdateMeta(it, draft.suburbOrLocation, draft.notes) },
                label = { Text("ERF / Stand Number") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("erf_number_input"),
            )
            OutlinedTextField(
                value = draft.suburbOrLocation,
                onValueChange = { onUpdateMeta(draft.erfNumber, it, draft.notes) },
                label = { Text("Suburb / Locality") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("erf_suburb_input"),
            )
            OutlinedTextField(
                value = draft.notes,
                onValueChange = { onUpdateMeta(draft.erfNumber, draft.suburbOrLocation, it) },
                label = { Text("Survey Notes (beacons, gates, slope)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("erf_notes_input"),
            )
        }
    }

    // Boundary Leg Schedule
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Boundary Leg Schedule",
                style = MaterialTheme.typography.titleLarge,
            )
            draft.metrics.edges.forEachIndexed { index, edge ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${edge.fromLabel} → ${edge.toLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = ErfGeometry.formatDistance(edge.lengthMeters),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = "${edge.bearingDegrees.toInt()}° ${edge.cardinalBearing}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (index < draft.metrics.edges.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    subValue: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
