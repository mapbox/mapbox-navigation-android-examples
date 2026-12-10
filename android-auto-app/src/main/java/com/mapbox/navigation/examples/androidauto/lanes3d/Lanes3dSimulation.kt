package com.mapbox.navigation.examples.androidauto.lanes3d

import android.annotation.SuppressLint
import androidx.annotation.UiThread
import com.mapbox.common.location.Location
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.ExperimentalPreviewMapboxNavigationAPI
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.replay.route.ReplayRouteMapper
import com.mapbox.navigation.core.replay.route.ReplayRouteSession
import com.mapbox.navigation.core.replay.route.ReplayRouteSessionOptions
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.core.trip.session.TripSessionState
import com.mapbox.navigation.examples.androidauto.app.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The SIMULATION setting of the 3D lanes session.
 *
 * When enabled, navigation uses simulated locations instead of the device:
 * - the location jumps to [START_POINT], an area with HD map coverage;
 * - with a route, [ReplayRouteSession] drives along it from where the simulated location is.
 *
 * When disabled, the trip session goes back to the app default ([MainActivity.startTripSession]).
 * The setting is shared by the car and the phone because they share one [MapboxNavigation].
 * It is on by default and kept in memory only, so it is on again after every app start.
 *
 * Toggling the setting never starts a trip session (that is billed); it only switches the
 * location source of a session that is already running, or of the next one the user starts.
 */
@OptIn(ExperimentalPreviewMapboxNavigationAPI::class)
@UiThread
internal object Lanes3dSimulation {

    /** Golden Gate Bridge, San Francisco. */
    val START_POINT: Point = Point.fromLngLat(-122.47671557148566, 37.80840001116988)

    private val enabledMutable = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = enabledMutable.asStateFlow()

    // locationResetEnabled(false): do not replace the simulated location with the device one
    // when the replay resets; this object pushes the simulated location itself.
    private val replayRouteSession by lazy {
        ReplayRouteSession().setOptions(
            ReplayRouteSessionOptions.Builder().locationResetEnabled(false).build(),
        )
    }

    private var isReplayRegistered = false
    private var lastSimulatedLocation: Location? = null

    private val locationObserver = object : LocationObserver {
        override fun onNewRawLocation(rawLocation: Location) {
            lastSimulatedLocation = rawLocation
        }

        override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) = Unit
    }

    // When the route is cleared, ReplayRouteSession resets the trip session and, with location
    // reset disabled, nothing is played anymore. Keep the puck where the simulated car stopped.
    private val routesObserver = RoutesObserver { result ->
        if (result.navigationRoutes.isEmpty()) {
            val navigation = MapboxNavigationApp.current() ?: return@RoutesObserver
            val location = lastSimulatedLocation
            val point = location?.let { Point.fromLngLat(it.longitude, it.latitude) } ?: START_POINT
            pushLocationAfterReset(navigation, point)
        }
    }

    private val navigationObserver = object : MapboxNavigationObserver {
        override fun onAttached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.registerLocationObserver(locationObserver)
            mapboxNavigation.registerRoutesObserver(routesObserver)
        }

        override fun onDetached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.unregisterLocationObserver(locationObserver)
            mapboxNavigation.unregisterRoutesObserver(routesObserver)
        }
    }

    @SuppressLint("MissingPermission")
    fun setEnabled(enabled: Boolean) {
        if (enabledMutable.value == enabled) return
        enabledMutable.value = enabled
        val navigation = MapboxNavigationApp.current() ?: return
        if (navigation.getTripSessionState() != TripSessionState.STARTED) return
        if (enabled) {
            start(navigation)
        } else {
            stop()
            if (MainActivity.USE_SIMULATED_ROUTE_REPLAY) {
                MainActivity.startTripSession(navigation, ignoreSimulationSetting = true)
            } else {
                // Switch the running replay session back to device locations.
                navigation.startTripSession()
            }
        }
    }

    /** Starts (or switches) the trip session to simulated locations at [START_POINT]. */
    fun start(navigation: MapboxNavigation) {
        // Only one replay may drive the replayer: stop the app-default one first.
        MainActivity.stopRouteReplay()
        if (!isReplayRegistered) {
            isReplayRegistered = true
            lastSimulatedLocation = null
            // Registering starts a replay trip session and resets it (see ReplayRouteSession).
            MapboxNavigationApp.registerObserver(replayRouteSession)
            // Registered after the replay so this RoutesObserver runs after the replay's one.
            MapboxNavigationApp.registerObserver(navigationObserver)
        }
        pushLocationAfterReset(navigation, START_POINT)
    }

    private fun stop() {
        if (!isReplayRegistered) return
        isReplayRegistered = false
        MapboxNavigationApp.unregisterObserver(navigationObserver)
        MapboxNavigationApp.unregisterObserver(replayRouteSession)
    }

    /**
     * Resets the trip session and plays one location at [point]. The reset callbacks run in
     * order, so this runs after any reset ReplayRouteSession has just requested and is not
     * cleared by it.
     */
    private fun pushLocationAfterReset(navigation: MapboxNavigation, point: Point) {
        navigation.resetTripSession {
            if (!isReplayRegistered) return@resetTripSession
            val replayer = navigation.mapboxReplayer
            replayer.clearEvents()
            replayer.pushEvents(listOf(ReplayRouteMapper.mapToUpdateLocation(0.0, point)))
            replayer.play()
        }
    }
}
