package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.AcmiLibraryScreen
import com.example.ui.screens.AnalysisDashboardScreen
import com.example.ui.screens.MapScreen
import com.example.ui.screens.ViewportScreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.HudCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextSecondary

const val ROUTE_VIEWPORT = "viewport"
const val ROUTE_MAP = "map"
const val ROUTE_ANALYSIS = "analysis"
const val ROUTE_LIBRARY = "library"

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestinationItem(
        route = ROUTE_VIEWPORT,
        labelRes = R.string.nav_viewport,
        selectedIcon = Icons.Filled.Public,
        unselectedIcon = Icons.Outlined.Public,
        testTag = "nav_tab_viewport"
    ),
    NavDestinationItem(
        route = ROUTE_MAP,
        labelRes = R.string.nav_map,
        selectedIcon = Icons.Filled.Map,
        unselectedIcon = Icons.Outlined.Map,
        testTag = "nav_tab_map"
    ),
    NavDestinationItem(
        route = ROUTE_ANALYSIS,
        labelRes = R.string.nav_analysis,
        selectedIcon = Icons.Filled.Analytics,
        unselectedIcon = Icons.Outlined.Analytics,
        testTag = "nav_tab_analysis"
    ),
    NavDestinationItem(
        route = ROUTE_LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.FolderOpen,
        unselectedIcon = Icons.Outlined.FolderOpen,
        testTag = "nav_tab_library"
    )
)

@Composable
private fun rememberFlightViewModel(): FlightViewModel {
    val application = LocalContext.current.applicationContext as Application
    val factory = remember(application) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FlightViewModel(application) as T
            }
        }
    }
    return viewModel(factory = factory)
}

@Composable
fun FlightScopeApp(
    viewModel: FlightViewModel = rememberFlightViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_VIEWPORT

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Shared Android Storage Access Framework document picker for real ACMI files
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importAcmiUri(uri) {
                navigateTo(ROUTE_VIEWPORT)
            }
        }
    }

    // Files shared from other apps (e.g. AlpineQuest GPX) or opened with FlightScope
    val incoming = com.example.IncomingShare.pending
    androidx.compose.runtime.LaunchedEffect(incoming) {
        val p = com.example.IncomingShare.pending ?: return@LaunchedEffect
        com.example.IncomingShare.pending = null
        when (p.kind) {
            com.example.IncomingKind.ACMI -> viewModel.importAcmiUri(p.uri) { navigateTo(ROUTE_VIEWPORT) }
            com.example.IncomingKind.GPX -> viewModel.importGpxUri(p.uri) { navigateTo(ROUTE_VIEWPORT) }
        }
        navigateTo(ROUTE_VIEWPORT)
    }

    // Native Android Storage Access Framework document picker for .gpx files
    val openGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importGpxUri(uri) {
                navigateTo(ROUTE_VIEWPORT)
            }
        }
    }

    // Save-as picker for exported CSV/GPX files (Storage Access Framework, no storage permission needed)
    var pendingExport by remember { mutableStateOf<ExportRequest?>(null) }
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        val req = pendingExport
        pendingExport = null
        if (uri != null && req != null) viewModel.exportRecording(req, uri)
    }
    val exportGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri: Uri? ->
        val req = pendingExport
        pendingExport = null
        if (uri != null && req != null) viewModel.exportRecording(req, uri)
    }
    fun launchExport(request: ExportRequest) {
        pendingExport = request
        val name = viewModel.suggestedExportName(request)
        if (request.format == ExportFormat.GPX) exportGpxLauncher.launch(name) else exportCsvLauncher.launch(name)
    }

    val chartCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? -> if (uri != null) viewModel.exportChartCsv(uri) }

    fun launchAcmiPicker() {
        openDocumentLauncher.launch(arrayOf("*/*", "text/plain", "application/zip"))
    }

    fun launchGpxPicker() {
        openGpxLauncher.launch(arrayOf("*/*", "application/gpx+xml", "application/xml", "text/xml"))
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail && !ViewportFullscreenState.active) {
                    NavigationBar(
                        containerColor = AvionicsSlate,
                        tonalElevation = 0.dp
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = HudCyan,
                                    selectedTextColor = HudCyan,
                                    indicatorColor = HudCyan.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !ViewportFullscreenState.active) {
                    NavigationRail(
                        containerColor = AvionicsSlate,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.weight(1f))
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = HudCyan,
                                    selectedTextColor = HudCyan,
                                    indicatorColor = HudCyan.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(RadarGridLine)
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_VIEWPORT,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable(ROUTE_VIEWPORT) {
                        ViewportScreen(
                            uiState = uiState,
                            onSelectAircraft = viewModel::selectAircraft,
                            onSelectGpxTrack = viewModel::selectGpxTrack,
                            onSelectCameraPreset = viewModel::selectCameraPreset,
                            onOrbitDrag = viewModel::adjustCameraOrbit,
                            onPanDrag = viewModel::adjustCameraPan,
                            onPinchZoom = viewModel::adjustCameraZoom,
                            onToggleGestureMode = viewModel::setGestureMode,
                            onResetCamera = viewModel::resetCamera,
                            onToggleTrails = viewModel::toggleTrailHistory,
                            onToggleFuturePath = viewModel::toggleFuturePath,
                            onToggleDropLines = viewModel::toggleDropLines,
                            onToggleGrid = viewModel::toggleGroundGrid,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeek = viewModel::seekTo,
                            onRewind10s = { viewModel.rewindBy(10.0) },
                            onForward10s = { viewModel.forwardBy(10.0) },
                            onSelectSpeed = viewModel::setPlaybackSpeed,
                            onToggleGpxTimestampSync = viewModel::toggleAssociationTimestampSync,
                            onAssociateGpx = viewModel::associateGpxWithAcmi,
                            onOpenLibrary = { navigateTo(ROUTE_LIBRARY) },
                            onRequestImportAcmi = ::launchAcmiPicker,
                            onRequestImportGpx = ::launchGpxPicker,
                            onAdjustFreeCameraAlt = viewModel::adjustFreeCameraAltitude,
                            onDiagnosticsUpdated = viewModel::updateRendererDiagnostics,
                            onClearParsingErrors = viewModel::clearParsingErrors,
                            cacheManager = viewModel.mapCacheManager,
                            onSelectMapLayer = viewModel::selectMapLayer,
                            onCustomizeAircraft = viewModel::updateAircraftCustomization,
                            onResetAircraftCustomization = viewModel::resetAircraftCustomization,
                            onCustomizeGpxTrack = viewModel::updateGpxTrackCustomization,
                            onResetGpxTrackCustomization = viewModel::resetGpxTrackCustomization,
                            onCycleTerrainRelief = viewModel::cycleTerrainReliefScale,
                            onCycleAircraftScale = viewModel::cycleAircraftScaleMultiplier,
                            onCycleGroundCalibration = viewModel::cycleGroundCalibrationMode
                        )
                    }

                    composable(ROUTE_MAP) {
                        MapScreen(
                            uiState = uiState,
                            cacheManager = viewModel.mapCacheManager,
                            onSelectMapLayer = viewModel::selectMapLayer,
                            onToggleFollowCursor = viewModel::toggleMapFollowCursor,
                            onToggleForceOffline = viewModel::toggleMapForceOfflineMode,
                            onViewportChanged = viewModel::updateMapViewportTelemetry,
                            onDownloadCorridor = { viewModel.downloadOfflineCorridorForActiveTracks() },
                            onDeleteRegion = viewModel::deleteOfflineMapRegion,
                            onClearDownloadState = viewModel::clearMapDownloadState,
                            onSelectAircraft = viewModel::selectAircraft,
                            onSelectGpxTrack = viewModel::selectGpxTrack,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeek = viewModel::seekTo,
                            onRewind10s = { viewModel.rewindBy(10.0) },
                            onForward10s = { viewModel.forwardBy(10.0) },
                            onSelectSpeed = viewModel::setPlaybackSpeed,
                            onOpen3DScope = { navigateTo(ROUTE_VIEWPORT) },
                            onRequestImportAcmi = ::launchAcmiPicker,
                            onRequestImportGpx = ::launchGpxPicker
                        )
                    }

                    composable(ROUTE_ANALYSIS) {
                        AnalysisDashboardScreen(
                            uiState = uiState,
                            onSelectFilterAircraft = viewModel::setAnalysisFilter,
                            onSelectGpxTrack = viewModel::selectGpxTrack,
                            onSeekToTime = viewModel::seekTo,
                            onJumpToEventIn3D = { timeSec, aircraftId ->
                                viewModel.selectAircraft(aircraftId)
                                viewModel.seekTo(timeSec)
                                navigateTo(ROUTE_VIEWPORT)
                            },
                            onSelectAnalysisSeriesType = viewModel::selectAnalysisSeriesType,
                            onToggleCustomChannel = viewModel::toggleCustomChartChannel,
                            onSetMeasureA = viewModel::setMeasurePointA,
                            onSetMeasureB = viewModel::setMeasurePointB,
                            onExportChartCsv = { chartCsvLauncher.launch(viewModel.suggestedChartExportName()) },
                            onSelectCustomXAxis = viewModel::selectCustomChartXAxis,
                            onZoomChart = viewModel::adjustChartZoom,
                            onPanChartWindow = viewModel::panChartWindow,
                            onResetChartZoom = viewModel::resetChartZoom,
                            onSelectComparisonRefA = viewModel::selectComparisonRefA,
                            onSelectComparisonRefB = viewModel::selectComparisonRefB,
                            onRequestImportAcmi = ::launchAcmiPicker,
                            onRequestImportGpx = ::launchGpxPicker
                        )
                    }

                    composable(ROUTE_LIBRARY) {
                        AcmiLibraryScreen(
                            uiState = uiState,
                            onSelectAndOpenFlight = { flightId ->
                                viewModel.selectFlight(flightId)
                                navigateTo(ROUTE_VIEWPORT)
                            },
                            onSelectAndOpenGpx = { gpxId ->
                                viewModel.selectStandaloneGpx(gpxId)
                                navigateTo(ROUTE_VIEWPORT)
                            },
                            onRequestImportAcmi = ::launchAcmiPicker,
                            onRequestImportGpx = ::launchGpxPicker,
                            onDeleteLocalFlight = viewModel::deleteLocalFlight,
                            onDeleteLocalGpx = viewModel::deleteLocalGpx,
                            onAssociateGpx = viewModel::associateGpxWithAcmi,
                            onRemoveAssociation = viewModel::removeAssociation,
                            onDismissStatus = viewModel::clearStatusMessage,
                            onClearParsingErrors = viewModel::clearParsingErrors,
                            onRequestExport = ::launchExport
                        )
                    }
                }
            }
        }
    }
}
