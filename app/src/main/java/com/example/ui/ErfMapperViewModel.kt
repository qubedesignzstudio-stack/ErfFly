package com.example.ui

import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ErfPin
import com.example.data.ErfRepository
import com.example.data.ErfSurvey
import com.example.survey.AerialLayerMode
import com.example.survey.AerialTileManager
import com.example.survey.ErfGeometry
import com.example.survey.ErfMetrics
import com.example.survey.TileCoord
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AppTab {
    MAP_PINS,
    AERIAL_VIEW,
    SAVED_ERFS,
}

data class LiveGpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
)

data class SurveyDraftState(
    val editingErfId: String? = null,
    val erfNumber: String = "ERF 101",
    val suburbOrLocation: String = "",
    val notes: String = "",
    val pins: List<ErfPin> = emptyList(),
    val selectedPinIndex: Int? = null,
    val mapCenterLat: Double = -26.1076,
    val mapCenterLon: Double = 28.0567,
    val zoomLevel: Double = 18.0,
    val hasCenteredOnGpsOnce: Boolean = false,
    val useSatelliteTiles: Boolean = true,
    val aerialLayerMode: AerialLayerMode = AerialLayerMode.SATELLITE,
    val showEdgeLengths: Boolean = true,
    val showBearings: Boolean = true,
    val showAngles: Boolean = false,
    val showCoordinates: Boolean = false,
    val liveGpsFix: LiveGpsFix? = null,
    val metrics: ErfMetrics = ErfMetrics(),
    val isSaving: Boolean = false,
    val isExporting: Boolean = false,
    val tileRevision: Int = 0,
    val activeTab: AppTab = AppTab.MAP_PINS,
    val statusMessage: String? = null,
)

class ErfMapperViewModel(
    private val repository: ErfRepository,
    private val currentUserId: String,
    val tileManager: AerialTileManager = AerialTileManager(),
) : ViewModel() {

    private val _draft = MutableStateFlow(SurveyDraftState())
    val draft: StateFlow<SurveyDraftState> = _draft.asStateFlow()

    val savedErfsState: StateFlow<UiState<List<ErfSurvey>>> = repository.observeErfs(currentUserId)
        .map<List<ErfSurvey>, UiState<List<ErfSurvey>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing saved ERFs", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load saved ERFs"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading,
        )

    fun selectTab(tab: AppTab) {
        if (tab == AppTab.AERIAL_VIEW && _draft.value.pins.size < 3) {
            _draft.update {
                it.copy(
                    statusMessage = "Place at least 3 corner pins first to generate the aerial view.",
                )
            }
            return
        }
        _draft.update { it.copy(activeTab = tab) }
    }

    fun generateAerialView() {
        val currentPins = _draft.value.pins
        if (currentPins.size < 3) {
            _draft.update {
                it.copy(statusMessage = "Add at least 3 corner pins to generate an aerial view.")
            }
            return
        }
        _draft.update { it.copy(activeTab = AppTab.AERIAL_VIEW, selectedPinIndex = null) }
    }

    fun updateErfMeta(erfNumber: String, suburb: String, notes: String) {
        _draft.update {
            it.copy(
                erfNumber = erfNumber.take(60),
                suburbOrLocation = suburb.take(120),
                notes = notes.take(500),
            )
        }
    }

    fun updateMapViewport(centerLat: Double, centerLon: Double, zoom: Double) {
        _draft.update {
            it.copy(
                mapCenterLat = centerLat.coerceIn(-85.0, 85.0),
                mapCenterLon = centerLon.coerceIn(-180.0, 180.0),
                zoomLevel = zoom.coerceIn(3.0, 21.0),
            )
        }
    }

    fun toggleSatelliteTiles() {
        _draft.update { it.copy(useSatelliteTiles = !it.useSatelliteTiles) }
    }

    fun setAerialLayerMode(mode: AerialLayerMode) {
        _draft.update { it.copy(aerialLayerMode = mode) }
    }

    fun toggleOverlay(
        lengths: Boolean? = null,
        bearings: Boolean? = null,
        angles: Boolean? = null,
        coords: Boolean? = null,
    ) {
        _draft.update {
            it.copy(
                showEdgeLengths = lengths ?: it.showEdgeLengths,
                showBearings = bearings ?: it.showBearings,
                showAngles = angles ?: it.showAngles,
                showCoordinates = coords ?: it.showCoordinates,
            )
        }
    }

    fun onLiveLocationUpdate(lat: Double, lon: Double, accuracyMeters: Double) {
        _draft.update { state ->
            val shouldCenter = !state.hasCenteredOnGpsOnce && state.pins.isEmpty()
            state.copy(
                liveGpsFix = LiveGpsFix(lat, lon, accuracyMeters),
                mapCenterLat = if (shouldCenter) lat else state.mapCenterLat,
                mapCenterLon = if (shouldCenter) lon else state.mapCenterLon,
                zoomLevel = if (shouldCenter) 18.5 else state.zoomLevel,
                hasCenteredOnGpsOnce = true,
            )
        }
    }

    fun centerOnLiveGps() {
        val fix = _draft.value.liveGpsFix
        if (fix == null) {
            _draft.update {
                it.copy(statusMessage = "Waiting for GPS signal. Tap the map or search an address.")
            }
            return
        }
        _draft.update {
            it.copy(
                mapCenterLat = fix.latitude,
                mapCenterLon = fix.longitude,
                zoomLevel = it.zoomLevel.coerceAtLeast(18.5),
            )
        }
    }

    fun dropGpsPin(): Boolean {
        val fix = _draft.value.liveGpsFix
        if (fix == null) {
            _draft.update {
                it.copy(statusMessage = "No GPS fix yet. Enable location or tap directly on the map.")
            }
            return false
        }
        addPinAt(fix.latitude, fix.longitude, fix.accuracyMeters)
        return true
    }

    fun addPinAt(lat: Double, lon: Double, accuracyMeters: Double = 0.0, customLabel: String? = null) {
        _draft.update { state ->
            if (state.pins.size >= 50) {
                return@update state.copy(statusMessage = "Maximum 50 boundary pins reached for one ERF.")
            }
            val nextIdx = state.pins.size
            val newPin = ErfPin(
                label = customLabel?.ifBlank { null } ?: "P${nextIdx + 1}",
                latitude = lat,
                longitude = lon,
                accuracyMeters = accuracyMeters,
                orderIndex = nextIdx.toLong(),
            )
            val updatedPins = state.pins + newPin
            state.copy(
                pins = updatedPins,
                selectedPinIndex = nextIdx,
                metrics = ErfGeometry.computeMetrics(updatedPins),
            )
        }
    }

    fun selectPin(index: Int?) {
        _draft.update { it.copy(selectedPinIndex = index) }
    }

    fun movePin(index: Int, newLat: Double, newLon: Double) {
        _draft.update { state ->
            if (index !in state.pins.indices) return@update state
            val updated = state.pins.toMutableList()
            updated[index] = updated[index].copy(
                latitude = newLat.coerceIn(-85.0, 85.0),
                longitude = newLon.coerceIn(-180.0, 180.0),
                accuracyMeters = 0.0,
            )
            state.copy(
                pins = updated,
                metrics = ErfGeometry.computeMetrics(updated),
            )
        }
    }

    fun updatePinDetails(index: Int, label: String, lat: Double, lon: Double) {
        _draft.update { state ->
            if (index !in state.pins.indices) return@update state
            val updated = state.pins.toMutableList()
            updated[index] = updated[index].copy(
                label = label.trim().take(24).ifBlank { "P${index + 1}" },
                latitude = lat.coerceIn(-85.0, 85.0),
                longitude = lon.coerceIn(-180.0, 180.0),
            )
            state.copy(
                pins = updated,
                metrics = ErfGeometry.computeMetrics(updated),
                statusMessage = "Updated ${updated[index].label}",
            )
        }
    }

    fun deletePin(index: Int) {
        _draft.update { state ->
            if (index !in state.pins.indices) return@update state
            val updated = state.pins.filterIndexed { i, _ -> i != index }
                .mapIndexed { idx, pin ->
                    val autoLabel = if (pin.label.matches(Regex("^P\\d+$"))) "P${idx + 1}" else pin.label
                    pin.copy(label = autoLabel, orderIndex = idx.toLong())
                }
            state.copy(
                pins = updated,
                selectedPinIndex = null,
                metrics = ErfGeometry.computeMetrics(updated),
            )
        }
    }

    fun undoLastPin() {
        _draft.update { state ->
            if (state.pins.isEmpty()) return@update state
            val updated = state.pins.dropLast(1)
            state.copy(
                pins = updated,
                selectedPinIndex = null,
                metrics = ErfGeometry.computeMetrics(updated),
            )
        }
    }

    fun clearPins() {
        _draft.update { state ->
            state.copy(
                pins = emptyList(),
                selectedPinIndex = null,
                metrics = ErfMetrics(),
            )
        }
    }

    fun sortPerimeter() {
        _draft.update { state ->
            if (state.pins.size < 3) return@update state
            val sorted = ErfGeometry.sortPinsCounterClockwise(state.pins).mapIndexed { idx, pin ->
                val label = if (pin.label.matches(Regex("^P\\d+$"))) "P${idx + 1}" else pin.label
                pin.copy(label = label, orderIndex = idx.toLong())
            }
            state.copy(
                pins = sorted,
                selectedPinIndex = null,
                metrics = ErfGeometry.computeMetrics(sorted),
                statusMessage = "Boundary pins ordered around perimeter.",
            )
        }
    }

    fun loadErf(erf: ErfSurvey, openAerialView: Boolean) {
        val sortedPins = erf.pins.sortedBy { it.orderIndex }
        val metrics = ErfGeometry.computeMetrics(sortedPins)
        val (centerLat, centerLon, zoom) = ErfGeometry.fitCenterAndZoom(
            pins = sortedPins,
            viewportWidthPx = 900f,
            viewportHeightPx = 900f,
        )
        _draft.update { state ->
            state.copy(
                editingErfId = erf.id.takeIf { it.isNotBlank() },
                erfNumber = erf.erfNumber,
                suburbOrLocation = erf.suburbOrLocation,
                notes = erf.notes,
                pins = sortedPins,
                selectedPinIndex = null,
                mapCenterLat = if (sortedPins.isNotEmpty()) centerLat else state.mapCenterLat,
                mapCenterLon = if (sortedPins.isNotEmpty()) centerLon else state.mapCenterLon,
                zoomLevel = if (sortedPins.isNotEmpty()) zoom else state.zoomLevel,
                metrics = metrics,
                activeTab = if (openAerialView && sortedPins.size >= 3) AppTab.AERIAL_VIEW else AppTab.MAP_PINS,
            )
        }
    }

    fun startNewErf() {
        _draft.update { state ->
            state.copy(
                editingErfId = null,
                erfNumber = "ERF ${(100..999).random()}",
                suburbOrLocation = "",
                notes = "",
                pins = emptyList(),
                selectedPinIndex = null,
                metrics = ErfMetrics(),
                activeTab = AppTab.MAP_PINS,
                statusMessage = "Started a new ERF boundary survey.",
            )
        }
    }

    fun saveCurrentErf() {
        val state = _draft.value
        if (state.erfNumber.isBlank()) {
            _draft.update { it.copy(statusMessage = "Enter an ERF number before saving.") }
            return
        }
        if (state.pins.size < 3) {
            _draft.update { it.copy(statusMessage = "Map at least 3 boundary pins before saving.") }
            return
        }
        if (state.isSaving) return

        viewModelScope.launch {
            _draft.update { it.copy(isSaving = true) }
            val result = repository.saveErf(
                existingId = state.editingErfId,
                erfNumber = state.erfNumber,
                suburbOrLocation = state.suburbOrLocation,
                notes = state.notes,
                pins = state.pins,
                areaSqMeters = state.metrics.areaSqMeters,
                perimeterMeters = state.metrics.perimeterMeters,
            )
            result.fold(
                onSuccess = { savedId ->
                    _draft.update {
                        it.copy(
                            editingErfId = savedId,
                            isSaving = false,
                            statusMessage = "Saved ${state.erfNumber.trim()} to your cloud library.",
                        )
                    }
                },
                onFailure = { err ->
                    _draft.update {
                        it.copy(
                            isSaving = false,
                            statusMessage = err.localizedMessage ?: "Failed to save ERF survey.",
                        )
                    }
                },
            )
        }
    }

    fun deleteSavedErf(erfId: String) {
        viewModelScope.launch {
            val result = repository.deleteErf(erfId)
            result.fold(
                onSuccess = {
                    _draft.update { state ->
                        val clearedEditing = if (state.editingErfId == erfId) null else state.editingErfId
                        state.copy(
                            editingErfId = clearedEditing,
                            statusMessage = "ERF survey deleted.",
                        )
                    }
                },
                onFailure = { err ->
                    _draft.update {
                        it.copy(statusMessage = err.localizedMessage ?: "Failed to delete ERF survey.")
                    }
                },
            )
        }
    }

    fun requestMissingTiles(coords: List<TileCoord>) {
        if (coords.isEmpty()) return
        viewModelScope.launch {
            val loadedCount = tileManager.fetchMissingTiles(coords)
            if (loadedCount > 0) {
                _draft.update { it.copy(tileRevision = it.tileRevision + 1) }
            }
        }
    }

    fun jumpToCoordinates(lat: Double, lon: Double) {
        _draft.update {
            it.copy(
                mapCenterLat = lat.coerceIn(-85.0, 85.0),
                mapCenterLon = lon.coerceIn(-180.0, 180.0),
                zoomLevel = 18.5,
                statusMessage = "Centered map at ${ErfGeometry.formatCoord(lat)}, ${ErfGeometry.formatCoord(lon)}",
            )
        }
    }

    @Suppress("DEPRECATION")
    fun searchLocation(context: Context, query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return

        // Support direct "lat, lon" paste
        val latLonParts = trimmed.split(",").map { it.trim().toDoubleOrNull() }
        if (latLonParts.size == 2 && latLonParts[0] != null && latLonParts[1] != null) {
            jumpToCoordinates(latLonParts[0]!!, latLonParts[1]!!)
            return
        }

        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    if (!Geocoder.isPresent()) return@withContext null
                    val geocoder = Geocoder(context, Locale.getDefault())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        var resultPair: Pair<Double, Double>? = null
                        val latch = java.util.concurrent.CountDownLatch(1)
                        geocoder.getFromLocationName(trimmed, 1) { addresses ->
                            val first = addresses.firstOrNull()
                            if (first != null) {
                                resultPair = first.latitude to first.longitude
                            }
                            latch.countDown()
                        }
                        latch.await(4, java.util.concurrent.TimeUnit.SECONDS)
                        resultPair
                    } else {
                        val addresses = geocoder.getFromLocationName(trimmed, 1)
                        val first = addresses?.firstOrNull()
                        first?.let { it.latitude to it.longitude }
                    }
                } catch (_: Exception) {
                    null
                }
            }

            if (found != null) {
                _draft.update {
                    it.copy(
                        mapCenterLat = found.first,
                        mapCenterLon = found.second,
                        zoomLevel = 18.0,
                        suburbOrLocation = it.suburbOrLocation.ifBlank { trimmed },
                        statusMessage = "Moved map to $trimmed",
                    )
                }
            } else {
                _draft.update {
                    it.copy(
                        statusMessage = "Location not found. Try a street/city name or paste 'lat, lon'.",
                    )
                }
            }
        }
    }

    fun exportAndShareAerialPng(context: Context) {
        val state = _draft.value
        if (state.pins.size < 3) {
            _draft.update { it.copy(statusMessage = "Map at least 3 pins before exporting an aerial view.") }
            return
        }
        if (state.isExporting) return

        viewModelScope.launch {
            _draft.update { it.copy(isExporting = true) }
            try {
                val bmp = tileManager.renderAerialSheetBitmap(
                    erfNumber = state.erfNumber,
                    suburb = state.suburbOrLocation,
                    pins = state.pins,
                    metrics = state.metrics,
                    mode = state.aerialLayerMode,
                    showLengths = state.showEdgeLengths,
                    showBearings = state.showBearings,
                    showAngles = state.showAngles,
                )
                tileManager.shareAerialBitmap(context, bmp, state.erfNumber)
                _draft.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Aerial PNG generated and ready to share.",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _draft.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = e.localizedMessage ?: "Failed to export aerial image.",
                    )
                }
            }
        }
    }

    fun showStatusMessage(message: String) {
        _draft.update { it.copy(statusMessage = message) }
    }

    fun clearStatusMessage() {
        _draft.update { it.copy(statusMessage = null) }
    }

    private companion object {
        const val TAG = "ErfMapperVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
