package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.ErfRepository
import com.example.ui.screens.AerialViewScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.MapSurveyScreen
import com.example.ui.screens.SavedErfsScreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedErfMapperHost(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedErfMapperHost(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: ErfMapperViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ErfMapperViewModel(
                    repository = ErfRepository(db),
                    currentUserId = currentUserId,
                )
            }
        },
    )

    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val savedErfsState by viewModel.savedErfsState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(draft.statusMessage) {
        val msg = draft.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    if (draft.activeTab != AppTab.MAP_PINS) {
        BackHandler {
            viewModel.selectTab(AppTab.MAP_PINS)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (draft.activeTab) {
                                AppTab.MAP_PINS -> "ERF Boundary Pins"
                                AppTab.AERIAL_VIEW -> draft.erfNumber.ifBlank { "Aerial View" }
                                AppTab.SAVED_ERFS -> "Saved ERFs"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { viewModel.startNewErf() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("new_erf_button"),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.action_new_erf))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { signOut(credentialManager, scope) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sign_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(R.string.auth_sign_out),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        NavigationBarItem(
                            selected = draft.activeTab == AppTab.MAP_PINS,
                            onClick = { viewModel.selectTab(AppTab.MAP_PINS) },
                            icon = { Icon(Icons.Default.LocationOn, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_map_pins)) },
                            modifier = Modifier.testTag("nav_map_pins"),
                        )
                        NavigationBarItem(
                            selected = draft.activeTab == AppTab.AERIAL_VIEW,
                            onClick = { viewModel.selectTab(AppTab.AERIAL_VIEW) },
                            icon = { Icon(Icons.Default.Layers, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_aerial_view)) },
                            modifier = Modifier.testTag("nav_aerial_view"),
                        )
                        NavigationBarItem(
                            selected = draft.activeTab == AppTab.SAVED_ERFS,
                            onClick = { viewModel.selectTab(AppTab.SAVED_ERFS) },
                            icon = { Icon(Icons.Default.Bookmarks, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_saved_erfs)) },
                            modifier = Modifier.testTag("nav_saved_erfs"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        NavigationRailItem(
                            selected = draft.activeTab == AppTab.MAP_PINS,
                            onClick = { viewModel.selectTab(AppTab.MAP_PINS) },
                            icon = { Icon(Icons.Default.LocationOn, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_map_pins)) },
                            modifier = Modifier.testTag("rail_map_pins"),
                        )
                        NavigationRailItem(
                            selected = draft.activeTab == AppTab.AERIAL_VIEW,
                            onClick = { viewModel.selectTab(AppTab.AERIAL_VIEW) },
                            icon = { Icon(Icons.Default.Layers, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_aerial_view)) },
                            modifier = Modifier.testTag("rail_aerial_view"),
                        )
                        NavigationRailItem(
                            selected = draft.activeTab == AppTab.SAVED_ERFS,
                            onClick = { viewModel.selectTab(AppTab.SAVED_ERFS) },
                            icon = { Icon(Icons.Default.Bookmarks, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_saved_erfs)) },
                            modifier = Modifier.testTag("rail_saved_erfs"),
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (draft.activeTab) {
                        AppTab.MAP_PINS -> MapSurveyScreen(
                            draft = draft,
                            tileManager = viewModel.tileManager,
                            onLiveLocation = viewModel::onLiveLocationUpdate,
                            onViewportChanged = viewModel::updateMapViewport,
                            onRequestTiles = viewModel::requestMissingTiles,
                            onTapMap = { lat, lon -> viewModel.addPinAt(lat, lon) },
                            onSelectPin = viewModel::selectPin,
                            onDragPin = viewModel::movePin,
                            onUpdatePin = viewModel::updatePinDetails,
                            onDeletePin = viewModel::deletePin,
                            onDropGpsPin = { viewModel.dropGpsPin() },
                            onCenterGps = viewModel::centerOnLiveGps,
                            onToggleSatellite = viewModel::toggleSatelliteTiles,
                            onUndoPin = viewModel::undoLastPin,
                            onClearPins = viewModel::clearPins,
                            onSortPerimeter = viewModel::sortPerimeter,
                            onSearchLocation = { query -> viewModel.searchLocation(context, query) },
                            onGenerateAerial = viewModel::generateAerialView,
                            onShowMessage = viewModel::showStatusMessage,
                        )

                        AppTab.AERIAL_VIEW -> AerialViewScreen(
                            draft = draft,
                            tileManager = viewModel.tileManager,
                            onLayerModeChanged = viewModel::setAerialLayerMode,
                            onToggleOverlay = viewModel::toggleOverlay,
                            onUpdateMeta = viewModel::updateErfMeta,
                            onRequestTiles = viewModel::requestMissingTiles,
                            onSaveErf = viewModel::saveCurrentErf,
                            onShareAerialPng = { viewModel.exportAndShareAerialPng(context) },
                            onEditPins = { viewModel.selectTab(AppTab.MAP_PINS) },
                        )

                        AppTab.SAVED_ERFS -> SavedErfsScreen(
                            erfsState = savedErfsState,
                            onOpenAerial = { erf -> viewModel.loadErf(erf, openAerialView = true) },
                            onEditPins = { erf -> viewModel.loadErf(erf, openAerialView = false) },
                            onDeleteErf = viewModel::deleteSavedErf,
                            onStartNewErf = viewModel::startNewErf,
                        )
                    }
                }
            }
        }
    }
}
