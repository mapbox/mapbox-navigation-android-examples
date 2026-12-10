package com.mapbox.navigation.examples.androidauto.app

import android.Manifest
import android.annotation.SuppressLint
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.mapbox.android.core.permissions.PermissionsManager
import com.mapbox.api.directions.v5.models.Bearing
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.common.location.Location
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.extension.compose.DisposableMapEffect
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.style.MapStyle
import com.mapbox.maps.logI
import com.mapbox.maps.plugin.gestures.OnMapLongClickListener
import com.mapbox.maps.plugin.locationcomponent.DefaultLocationProvider
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.navigation.base.ExperimentalPreviewMapboxNavigationAPI
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.extensions.applyLanguageAndVoiceUnitOptions
import com.mapbox.navigation.base.formatter.DistanceFormatterOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.coordination.scope.presenter.NavigationPresenter
import com.mapbox.navigation.coordination.scope.presenter.PresentersScreenContext
import com.mapbox.navigation.coordination.scope.presenter.map.CameraMode
import com.mapbox.navigation.coordination.scope.presenter.preview.RoutesPreviewPresenter
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.formatter.MapboxDistanceFormatter
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.lifecycle.requireMapboxNavigation
import com.mapbox.navigation.core.replay.route.ReplayRouteSession
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.core.trip.session.RouteProgressObserver
import com.mapbox.navigation.core.trip.session.TripSessionState
import com.mapbox.navigation.core.trip.session.TripSessionStateObserver
import com.mapbox.navigation.examples.androidauto.CarAppSyncComponent
import com.mapbox.navigation.examples.androidauto.PhoneScreen
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dCoordination
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dCoordination.logQuality
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dMapStyle
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dSimulation
import com.mapbox.navigation.tripdata.maneuver.api.MapboxManeuverApi
import com.mapbox.navigation.tripdata.maneuver.model.Maneuver
import com.mapbox.navigation.ui.androidauto.screenmanager.MapboxScreen
import com.mapbox.navigation.ui.components.maneuver.view.MapboxManeuverView

/**
 * Phone-side screen for the Android Auto example.
 *
 * Nav SDK v3 does not ship a turnkey drop-in UI (unlike v2's `NavigationView`), so this activity
 * renders its own minimal map + navigation UI and keeps [CarAppSyncComponent] in sync with the
 * car screen (see [PhoneScreen]): whichever side (phone or car) changes state first drives the
 * other one to mirror it.
 *
 * How to use this example:
 * - Tap "Start free drive" on the phone or Android Auto to start the billed trip session
 * - Long press on the map to request a route to that point
 * - Tap "Start navigation" to begin active guidance; this also switches the car screen
 * - Tap "Done" once arrived to go back to free drive
 *
 * The map is driven by the coordination layer, like the 3D lanes car screen: [NavigationPresenter]
 * draws the active route, the puck and the 3D lanes, and [RoutesPreviewPresenter] draws previewed
 * routes. See [Lanes3dCoordination].
 *
 * Location permissions are requested at startup - the car screen can't do this itself, and
 * without it neither the phone nor the car screen can start a trip session.
 */
@Suppress("COMPOSE_APPLIER_CALL_MISMATCH")
@OptIn(ExperimentalPreviewMapboxNavigationAPI::class)
class MainActivity : AppCompatActivity(), PhoneScreen {

    // The coordination layer draws the route line, the location puck and the 3D lanes, and drives
    // the camera. The navigation context is shared with the 3D lanes car screen.
    private val screenContext: PresentersScreenContext = PresentersScreenContext.create()
    private val navigationPresenter: NavigationPresenter =
        Lanes3dCoordination.createNavigationPresenter(screenContext)
    private val routesPreviewPresenter: RoutesPreviewPresenter = RoutesPreviewPresenter.create(
        Lanes3dCoordination.navigationContext,
        screenContext,
    ) {
        camera { overview { padding(OVERVIEW_PADDING) } }
    }
    private var isPreviewShown = false

    // Last navigation location, used as the origin of route requests.
    private var lastLocation: Location? = null

    private val maneuverApi by lazy {
        MapboxManeuverApi(
            MapboxDistanceFormatter(DistanceFormatterOptions.Builder(this).build()),
        )
    }
    private var maneuvers by mutableStateOf<List<Maneuver>>(emptyList())
    private var maneuverRouteId: String? = null

    private var uiState by mutableStateOf<CarAppUiState>(CarAppUiState.FreeDrive)
    private var hasLocationPermission by mutableStateOf(false)
    private var isTripSessionStarted by mutableStateOf(false)
    private var awaitingTripSessionPermission = false

    private val tripSessionStateObserver = TripSessionStateObserver { state ->
        isTripSessionStarted = state == TripSessionState.STARTED
    }

    private var awaitingPhoneActiveGuidance = false

    private val locationObserver = object : LocationObserver {
        override fun onNewRawLocation(rawLocation: Location) {
            // not handled
        }

        override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
            // The coordination layer reads locations from MapboxNavigation itself.
            lastLocation = locationMatcherResult.enhancedLocation
        }
    }

    // Arrival is detected in CarAppSyncComponent instead of here, so it keeps working while this
    // activity is backgrounded/locked and only the car screen is being driven.

    // The navigation presenter shows active routes (including reroutes) by itself; the preview
    // presenter needs the previewed routes explicitly.
    private val routesObserver = RoutesObserver { result ->
        renderRoutes(
            result.navigationRoutes.ifEmpty {
                mapboxNavigation.getRoutesPreview()?.routesList.orEmpty()
            },
            isPreview = result.navigationRoutes.isEmpty(),
        )
    }

    // Keeps the maneuver banner up to date.
    private val routeProgressObserver = RouteProgressObserver { routeProgress ->
        maneuverRouteId = routeProgress.navigationRoute.id
        maneuverApi.getManeuvers(routeProgress).fold(
            { error ->
                logI(LOG_TAG, "Maneuver update failed: ${error.errorMessage}")
                maneuvers = emptyList()
            },
            { maneuvers = it },
        )
    }

    private val mapboxNavigation: MapboxNavigation by requireMapboxNavigation(
        onResumedObserver = object : MapboxNavigationObserver {
            override fun onAttached(mapboxNavigation: MapboxNavigation) {
                hasLocationPermission = PermissionsManager.areLocationPermissionsGranted(this@MainActivity)
                mapboxNavigation.registerLocationObserver(locationObserver)
                mapboxNavigation.registerRoutesObserver(routesObserver)
                mapboxNavigation.registerRouteProgressObserver(routeProgressObserver)
                isTripSessionStarted = mapboxNavigation.getTripSessionState() == TripSessionState.STARTED
                mapboxNavigation.registerTripSessionStateObserver(tripSessionStateObserver)
                if (uiState is CarAppUiState.FreeDrive) {
                    uiState = CarAppUiStateReducer.reduce(
                        uiState,
                        MapboxScreen.ACTIVE_GUIDANCE,
                        mapboxNavigation.getNavigationRoutes(),
                    )
                }
            }

            override fun onDetached(mapboxNavigation: MapboxNavigation) {
                mapboxNavigation.unregisterLocationObserver(locationObserver)
                mapboxNavigation.unregisterRoutesObserver(routesObserver)
                mapboxNavigation.unregisterRouteProgressObserver(routeProgressObserver)
                mapboxNavigation.unregisterTripSessionStateObserver(tripSessionStateObserver)
            }
        },
    )

    // The car screen (MapboxScreen.NEEDS_LOCATION_PERMISSION) can only tell the driver
    // permissions are missing - it can't request them itself. The phone has to.
    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantedPermissions ->
        hasLocationPermission = PermissionsManager.areLocationPermissionsGranted(this)
        val shouldStartTripSession = awaitingTripSessionPermission
        awaitingTripSessionPermission = false
        if (grantedPermissions.values.any { it }) {
            logI(LOG_TAG, "Location permission granted")
            if (shouldStartTripSession) {
                startTripSessionIfPermitted()
            }
        } else {
            logI(LOG_TAG, "Location permission denied")
        }
    }

    @SuppressLint("MissingPermission")
    private fun startTripSessionIfPermitted() {
        if (!PermissionsManager.areLocationPermissionsGranted(this)) {
            logI(LOG_TAG, "Location permissions are not granted, trip session not started")
            awaitingTripSessionPermission = true
            locationPermissionRequest.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
            return
        }
        // Starting a trip session begins billing, including in free drive.
        // Only start after the user taps "Start free drive", never on resume or permission grant alone.
        startTripSession(mapboxNavigation)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        CarAppSyncComponent.getInstance().setPhoneScreen(lifecycle, this)

        if (!PermissionsManager.areLocationPermissionsGranted(this)) {
            locationPermissionRequest.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
            )
        }

        navigationPresenter.configure {
            camera {
                following { padding(FOLLOWING_PADDING) }
                routeOverview { padding(OVERVIEW_PADDING) }
            }
        }
        navigationPresenter.logQuality(lifecycleScope, LOG_TAG)

        setContent {
            Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                MapboxMapScreen()
                ManeuverBanner()
                CarAppStateOverlay()
                RecenterButton()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        screenContext.setMap(null)
        routesPreviewPresenter.destroy()
        navigationPresenter.destroy()
        maneuverApi.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun requestRoute(destination: Point) {
        if (!PermissionsManager.areLocationPermissionsGranted(this)) {
            logI(LOG_TAG, "Location permissions are not granted, route request ignored")
            return
        }
        val originLocation = lastLocation ?: run {
            logI(LOG_TAG, "No location fix yet, route request ignored")
            return
        }
        val originPoint = Point.fromLngLat(originLocation.longitude, originLocation.latitude)

        mapboxNavigation.requestRoutes(
            RouteOptions.builder()
                .applyDefaultNavigationOptions()
                .applyLanguageAndVoiceUnitOptions(this)
                .alternatives(true)
                .coordinatesList(listOf(originPoint, destination))
                // Provide the bearing for the origin so the returned route faces the direction
                // the puck is already moving in - otherwise the route can snap onto a road
                // pointing the opposite way, making the puck look disconnected from its start.
                .bearingsList(
                    originLocation.bearing?.let { bearing ->
                        listOf(Bearing.builder().angle(bearing).degrees(45.0).build(), null)
                    },
                )
                .layersList(listOf(mapboxNavigation.getZLevel(), null))
                .build(),
            object : NavigationRouterCallback {
                override fun onCanceled(routeOptions: RouteOptions, routerOrigin: String) {
                    logI(LOG_TAG, "Route request canceled")
                }

                override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                    logI(LOG_TAG, "Route request failed: $reasons")
                }

                override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: String) {
                    showRoutePreview(routes)
                }
            },
        )
    }

    private fun showRoutePreview(routes: List<NavigationRoute>) {
        mapboxNavigation.setRoutesPreview(routes)
    }

    @SuppressLint("MissingPermission")
    private fun startActiveGuidance(routes: List<NavigationRoute>) {
        val next = CarAppUiStateReducer.reduce(uiState, MapboxScreen.ACTIVE_GUIDANCE, routes)
        val activeGuidance = next as? CarAppUiState.ActiveGuidance ?: return
        awaitingPhoneActiveGuidance = true
        if (mapboxNavigation.getRoutesPreview() != null) {
            mapboxNavigation.moveRoutesFromPreviewToNavigator()
        } else {
            mapboxNavigation.setNavigationRoutes(activeGuidance.routes)
        }
        uiState = activeGuidance
        CarAppSyncComponent.getInstance().notifyActiveGuidance()
        renderRoutes(activeGuidance.routes, isPreview = false)
        applyCameraAction(CameraAction.FOLLOWING)
    }

    @SuppressLint("MissingPermission")
    private fun finishTrip() {
        awaitingPhoneActiveGuidance = false
        // routesObserver clears the route line in response to this.
        mapboxNavigation.setRoutesPreview(emptyList())
        mapboxNavigation.setNavigationRoutes(emptyList())
        uiState = CarAppUiStateReducer.reduce(uiState, MapboxScreen.FREE_DRIVE)
        CarAppSyncComponent.getInstance().notifyFreeDrive()
        applyCameraAction(uiState.cameraAction())
    }

    // PhoneScreen: called when the CAR screen changes state, so the phone can mirror it.
    override fun onFreeDrive() {
        // Removing the preview can report FreeDrive before the SDK confirms ActiveGuidance.
        if (awaitingPhoneActiveGuidance) return
        uiState = CarAppUiStateReducer.reduce(uiState, MapboxScreen.FREE_DRIVE)
        renderRoutes(emptyList(), isPreview = false)
        applyCameraAction(uiState.cameraAction())
    }

    override fun onRoutePreview(routes: List<NavigationRoute>) {
        awaitingPhoneActiveGuidance = false
        uiState = CarAppUiStateReducer.reduce(uiState, MapboxScreen.ROUTE_PREVIEW, routes)
        renderRoutes(routes, isPreview = true)
        applyCameraAction(uiState.cameraAction())
    }

    override fun onActiveGuidance(routes: List<NavigationRoute>) {
        // SDK state changes and car-screen echoes must not animate over the phone's instant move.
        val cameraAction = activeGuidanceCameraAction(uiState, awaitingPhoneActiveGuidance)
        awaitingPhoneActiveGuidance = false
        uiState = CarAppUiStateReducer.reduce(uiState, MapboxScreen.ACTIVE_GUIDANCE, routes)
        renderRoutes(routes, isPreview = false)
        applyCameraAction(cameraAction)
    }

    override fun onArrival(routes: List<NavigationRoute>) {
        uiState = CarAppUiStateReducer.reduce(uiState, MapboxScreen.ARRIVAL, routes)
        applyCameraAction(uiState.cameraAction())
    }

    private fun renderRoutes(routes: List<NavigationRoute>, isPreview: Boolean) {
        if (routes.firstOrNull()?.id != maneuverRouteId || routes.isEmpty()) {
            maneuvers = emptyList()
            maneuverRouteId = null
        }
        // Active routes are drawn by the navigation presenter straight from MapboxNavigation.
        val previewRoutes = if (isPreview) routes else emptyList()
        val wasPreviewShown = isPreviewShown
        isPreviewShown = previewRoutes.isNotEmpty()
        routesPreviewPresenter.setRoutes(previewRoutes)
        if (wasPreviewShown && !isPreviewShown) {
            screenContext.camera.activateCamera(navigationPresenter.camera)
        }
    }

    private fun applyCameraAction(action: CameraAction) {
        when (action) {
            CameraAction.FOLLOWING -> {
                navigationPresenter.camera.setMode(CameraMode.NAVIGATION)
                screenContext.camera.activateCamera(navigationPresenter.camera)
            }
            CameraAction.OVERVIEW -> if (isPreviewShown) {
                screenContext.camera.activateCamera(routesPreviewPresenter.camera)
            } else {
                navigationPresenter.camera.setMode(CameraMode.ROUTE_OVERVIEW)
                screenContext.camera.activateCamera(navigationPresenter.camera)
            }
            CameraAction.NONE -> Unit
        }
    }

    @SuppressLint("VisibleForTests")
    @Composable
    private fun MapboxMapScreen() {
        val deviceLocationProvider = remember { DefaultLocationProvider(this@MainActivity) }
        MapboxMap(
            modifier = Modifier.fillMaxSize(),
            onMapLongClickListener = OnMapLongClickListener { point ->
                requestRoute(point)
                true
            },
            // HD style, so the coordination layer can render the 3D lanes.
            style = { MapStyle(style = Lanes3dMapStyle.HD_STYLE_URI) },
            compass = {},
            // The Mapbox logo and attribution are required. Lift them above the full-width
            // bottom button, which would otherwise cover them.
            logo = { Logo(contentPadding = ornamentPadding(start = 4.dp)) },
            attribution = { Attribution(contentPadding = ornamentPadding(start = 92.dp)) },
        ) {
            DisposableMapEffect(Unit) { mapView ->
                screenContext.setMap(mapView)
                screenContext.camera.activateCamera(
                    if (isPreviewShown) routesPreviewPresenter.camera else navigationPresenter.camera,
                )

                // Before the trip session starts, center the map on the device location once.
                // Starting the trip session is billed, so it is not started just to show the map.
                var hasCenteredOnDeviceLocation = false
                val positionListener = OnIndicatorPositionChangedListener { point ->
                    if (!isTripSessionStarted && !hasCenteredOnDeviceLocation) {
                        hasCenteredOnDeviceLocation = true
                        mapView.mapboxMap.setCamera(
                            CameraOptions.Builder().center(point).zoom(15.0).build(),
                        )
                    }
                }
                mapView.location.addOnIndicatorPositionChangedListener(positionListener)

                onDispose {
                    mapView.location.removeOnIndicatorPositionChangedListener(positionListener)
                    screenContext.setMap(null)
                }
            }
            MapEffect(isTripSessionStarted, hasLocationPermission) { mapView ->
                // Show the device location only until the trip session starts. After that the
                // coordination layer draws its own puck from navigation's enhanced locations.
                mapView.location.setLocationProvider(deviceLocationProvider)
                mapView.location.enabled = hasLocationPermission && !isTripSessionStarted
            }
        }
    }

    @Composable
    private fun BoxScope.ManeuverBanner() {
        if (uiState !is CarAppUiState.ActiveGuidance || maneuvers.isEmpty()) return

        AndroidView(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(8.dp),
            factory = { MapboxManeuverView(it) },
            update = { it.renderManeuvers(ExpectedFactory.createValue(maneuvers)) },
        )
    }

    /**
     * Shown when no presenter camera drives the map, for example after the user panned or zoomed
     * it (map gestures make the coordination layer give up the camera). Tapping it hands the
     * camera back: to the route preview while a preview is shown, otherwise to navigation.
     */
    /** Padding of the logo and attribution, see [CarAppStateOverlay] for the bottom button. */
    private fun ornamentPadding(start: Dp): PaddingValues {
        val hasBottomButton = !isTripSessionStarted ||
            uiState is CarAppUiState.RoutePreview ||
            uiState is CarAppUiState.Arrival
        return PaddingValues(
            start = start,
            top = 4.dp,
            end = 4.dp,
            bottom = if (hasBottomButton) BOTTOM_BUTTON_HEIGHT else 4.dp,
        )
    }

    @Composable
    private fun BoxScope.RecenterButton() {
        val activeCamera by screenContext.camera.activeCamera.collectAsState()
        if (activeCamera != null || !isTripSessionStarted) return
        Button(
            onClick = {
                if (isPreviewShown) {
                    applyCameraAction(CameraAction.OVERVIEW)
                } else {
                    applyCameraAction(CameraAction.FOLLOWING)
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                // Above the full-width bottom buttons (Start navigation, Arrived - Done).
                .padding(end = 16.dp, bottom = 88.dp),
        ) {
            Text("Recenter")
        }
    }

    @Composable
    private fun BoxScope.CarAppStateOverlay() {
        if (!isTripSessionStarted) {
            Button(
                onClick = { startTripSessionIfPermitted() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Text("Start free drive")
            }
            return
        }

        when (val state = uiState) {
            is CarAppUiState.RoutePreview -> {
                Button(
                    onClick = { startActiveGuidance(state.routes) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Text("Start navigation")
                }
            }

            is CarAppUiState.Arrival -> {
                Button(
                    onClick = { finishTrip() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Text("Arrived - Done")
                }
            }

            CarAppUiState.FreeDrive, is CarAppUiState.ActiveGuidance -> {
                // no overlay controls needed
            }
        }
    }

    companion object {
        const val USE_SIMULATED_ROUTE_REPLAY = true

        private const val LOG_TAG = "MainActivity"
        private val FOLLOWING_PADDING = EdgeInsets(180.0, 40.0, 150.0, 40.0)

        // Full-width bottom button: 40.dp high plus 16.dp padding above and below.
        private val BOTTOM_BUTTON_HEIGHT = 72.dp
        private val OVERVIEW_PADDING = EdgeInsets(140.0, 40.0, 120.0, 40.0)
        private val replayRouteSession by lazy { ReplayRouteSession() }

        /**
         * Starts the trip session. When the 3D lanes SIMULATION setting is on, simulated
         * locations are used ([Lanes3dSimulation]); otherwise the app default applies.
         */
        @SuppressLint("MissingPermission")
        internal fun startTripSession(
            navigation: MapboxNavigation,
            useSimulatedRouteReplay: Boolean = USE_SIMULATED_ROUTE_REPLAY,
            ignoreSimulationSetting: Boolean = false,
        ) {
            if (!ignoreSimulationSetting && Lanes3dSimulation.enabled.value) {
                Lanes3dSimulation.start(navigation)
            } else if (useSimulatedRouteReplay) {
                // Share one replay observer between the phone and car lifecycles.
                MapboxNavigationApp.registerObserver(replayRouteSession)
                if (navigation.getTripSessionState() != TripSessionState.STARTED) {
                    navigation.startReplayTripSession()
                }
            } else if (navigation.getTripSessionState() != TripSessionState.STARTED) {
                navigation.startTripSession()
            }
        }

        /** Stops the app-default route replay, so another replay can drive the replayer. */
        internal fun stopRouteReplay() {
            MapboxNavigationApp.unregisterObserver(replayRouteSession)
        }
    }
}
