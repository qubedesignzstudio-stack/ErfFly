package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.survey.AerialLayerMode
import com.example.survey.AerialTileManager
import com.example.survey.ErfGeometry
import com.example.survey.TileCoord
import com.example.ui.SurveyDraftState
import com.example.ui.components.ErfMapCanvas
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.Locale

@Composable
fun MapSurveyScreen(
    draft: SurveyDraftState,
    tileManager: AerialTileManager,
    onLiveLocation: (Double, Double, Double) -> Unit,
    onViewportChanged: (Double, Double, Double) -> Unit,
    onRequestTiles: (List<TileCoord>) -> Unit,
    onTapMap: (Double, Double) -> Unit,
    onSelectPin: (Int?) -> Unit,
    onDragPin: (Int, Double, Double) -> Unit,
    onUpdatePin: (Int, String, Double, Double) -> Unit,
    onDeletePin: (Int) -> Unit,
    onDropGpsPin: () -> Unit,
    onCenterGps: () -> Unit,
    onToggleSatellite: () -> Unit,
    onUndoPin: () -> Unit,
    onClearPins: () -> Unit,
    onSortPerimeter: () -> Unit,
    onSearchLocation: (String) -> Unit,
    onGenerateAerial: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var pendingDropGpsAfterPermission by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        hasLocationPermission = granted
        if (!granted) {
            pendingDropGpsAfterPermission = false
            onShowMessage(context.getString(R.string.error_location_denied))
        } else if (pendingDropGpsAfterPermission) {
            pendingDropGpsAfterPermission = false
            onCenterGps()
        }
    }

    @SuppressLint("MissingPermission")
    DisposableEffect(hasLocationPermission) {
        if (!hasLocationPermission) {
            onDispose { }
        } else {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
                .setMinUpdateIntervalMillis(1500L)
                .build()
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val loc = result.lastLocation ?: return
                    onLiveLocation(loc.latitude, loc.longitude, loc.accuracy.toDouble())
                }
            }
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) {
                    onLiveLocation(loc.latitude, loc.longitude, loc.accuracy.toDouble())
                }
            }
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            onDispose {
                client.removeLocationUpdates(callback)
            }
        }
    }

    var showSearchDialog by remember { mutableStateOf(false) }
    var showManualPinDialog by remember { mutableStateOf(false) }
    var editingPinIdx by remember { mutableStateOf<Int?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        ErfMapCanvas(
            pins = draft.pins,
            metrics = draft.metrics,
            centerLat = draft.mapCenterLat,
            centerLon = draft.mapCenterLon,
            zoomLevel = draft.zoomLevel,
            layerMode = AerialLayerMode.SATELLITE,
            useSatelliteTiles = draft.useSatelliteTiles,
            tileManager = tileManager,
            tileRevision = draft.tileRevision,
            onRequestMissingTiles = onRequestTiles,
            liveGpsFix = draft.liveGpsFix,
            selectedPinIndex = draft.selectedPinIndex,
            showCrosshair = true,
            showEdgeLengths = true,
            showBearings = false,
            showAngles = false,
            showCoordinates = false,
            showNorthAndScale = true,
            showCentroidBadge = draft.pins.size >= 3,
            isInteractive = true,
            allowTapToPlacePin = true,
            onViewportChanged = onViewportChanged,
            onTapCoordinate = onTapMap,
            onSelectPin = onSelectPin,
            onDragPin = onDragPin,
            modifier = Modifier.fillMaxSize(),
        )

        // Top Telemetry HUD + Quick Controls
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.erfNumber.ifBlank { "New ERF" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val summary = if (draft.pins.size >= 3) {
                            "${ErfGeometry.formatAreaSqMeters(draft.metrics.areaSqMeters)}  •  ${ErfGeometry.formatDistance(draft.metrics.perimeterMeters)}  •  ${draft.pins.size} pins"
                        } else {
                            "${draft.pins.size} / 3+ corner pins placed — tap map or drop GPS"
                        }
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Surface(
                        color = if (draft.liveGpsFix != null) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.GpsFixed,
                                contentDescription = "GPS status",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = draft.liveGpsFix?.let {
                                    "±${String.format(Locale.US, "%.1f", it.accuracyMeters)}m"
                                } ?: "Manual",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Secondary toolbar strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = { showSearchDialog = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("search_location_button"),
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search location or coordinates")
                }

                FilledTonalIconButton(
                    onClick = {
                        if (!hasLocationPermission) {
                            pendingDropGpsAfterPermission = true
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        } else {
                            onCenterGps()
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("center_gps_button"),
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Center on GPS")
                }

                FilledTonalIconButton(
                    onClick = onToggleSatellite,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_satellite_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.SatelliteAlt,
                        contentDescription = "Toggle satellite imagery",
                        tint = if (draft.useSatelliteTiles) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                if (draft.pins.isNotEmpty()) {
                    FilledTonalIconButton(
                        onClick = onUndoPin,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("undo_pin_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.action_undo_pin))
                    }
                }

                if (draft.metrics.isSelfIntersecting) {
                    FilledTonalButton(
                        onClick = onSortPerimeter,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.testTag("sort_perimeter_button"),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Untangle", style = MaterialTheme.typography.labelLarge)
                    }
                } else if (draft.pins.size >= 4) {
                    FilledTonalIconButton(
                        onClick = onSortPerimeter,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("auto_sort_perimeter_button"),
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = stringResource(R.string.action_sort_perimeter))
                    }
                }
            }
        }

        // Bottom Survey Deck & Selected Pin Inspector
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val selectedPin = draft.selectedPinIndex?.let { idx ->
                draft.pins.getOrNull(idx)?.let { idx to it }
            }

            AnimatedVisibility(visible = selectedPin != null) {
                selectedPin?.let { (idx, pin) ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${pin.label} (Drag pin on map to adjust)",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "${ErfGeometry.formatCoord(pin.latitude)}, ${ErfGeometry.formatCoord(pin.longitude)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { editingPinIdx = idx },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("edit_selected_pin_button"),
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit pin coordinates")
                            }
                            IconButton(
                                onClick = { onDeletePin(idx) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_selected_pin_button"),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete selected pin",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (!hasLocationPermission) {
                                    pendingDropGpsAfterPermission = true
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        ),
                                    )
                                } else {
                                    onDropGpsPin()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drop_gps_pin_button"),
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_drop_gps_pin), maxLines = 1)
                        }

                        FilledTonalButton(
                            onClick = { onTapMap(draft.mapCenterLat, draft.mapCenterLon) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drop_crosshair_pin_button"),
                        ) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pin Crosshair", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = { showManualPinDialog = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("manual_coord_pin_button"),
                        ) {
                            Text("Enter Coords")
                        }

                        if (draft.pins.isNotEmpty()) {
                            TextButton(
                                onClick = onClearPins,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clear_pins_button"),
                            ) {
                                Text("Clear", color = MaterialTheme.colorScheme.error)
                            }
                        }

                        Button(
                            onClick = onGenerateAerial,
                            enabled = draft.pins.size >= 3,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("generate_aerial_button"),
                        ) {
                            Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_generate_aerial), maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    if (showSearchDialog) {
        SearchLocationDialog(
            onDismiss = { showSearchDialog = false },
            onSearch = { query ->
                showSearchDialog = false
                onSearchLocation(query)
            },
        )
    }

    if (showManualPinDialog) {
        PinCoordinateDialog(
            title = "Add Corner Pin by Coordinates",
            initialLabel = "P${draft.pins.size + 1}",
            initialLat = draft.mapCenterLat,
            initialLon = draft.mapCenterLon,
            onDismiss = { showManualPinDialog = false },
            onConfirm = { _, lat, lon ->
                showManualPinDialog = false
                onTapMap(lat, lon)
            },
        )
    }

    editingPinIdx?.let { idx ->
        draft.pins.getOrNull(idx)?.let { pin ->
            PinCoordinateDialog(
                title = "Edit ${pin.label}",
                initialLabel = pin.label,
                initialLat = pin.latitude,
                initialLon = pin.longitude,
                onDismiss = { editingPinIdx = null },
                onConfirm = { label, lat, lon ->
                    editingPinIdx = null
                    onUpdatePin(idx, label, lat, lon)
                },
            )
        }
    }
}

@Composable
private fun SearchLocationDialog(
    onDismiss: () -> Unit,
    onSearch: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to Address or Coordinates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter a suburb/street address or paste coordinates (e.g., -26.1076, 28.0567).",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Location or Lat, Lon") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSearch(query) },
                enabled = query.isNotBlank(),
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PinCoordinateDialog(
    title: String,
    initialLabel: String,
    initialLat: Double,
    initialLon: Double,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Double) -> Unit,
) {
    var label by remember { mutableStateOf(initialLabel) }
    var latText by remember { mutableStateOf(ErfGeometry.formatCoord(initialLat)) }
    var lonText by remember { mutableStateOf(ErfGeometry.formatCoord(initialLon)) }

    val parsedLat = latText.toDoubleOrNull()?.takeIf { it in -85.0..85.0 }
    val parsedLon = lonText.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(24) },
                    label = { Text("Beacon Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("Latitude (-85 to 85)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("Longitude (-180 to 180)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedLat != null && parsedLon != null) {
                        onConfirm(label, parsedLat, parsedLon)
                    }
                },
                enabled = parsedLat != null && parsedLon != null,
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
