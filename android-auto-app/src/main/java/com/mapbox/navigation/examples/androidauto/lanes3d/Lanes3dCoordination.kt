package com.mapbox.navigation.examples.androidauto.lanes3d

import com.mapbox.maps.logI
import com.mapbox.navigation.coordination.scope.presenter.NavigationPresenter
import com.mapbox.navigation.coordination.scope.presenter.PresentersNavigationContext
import com.mapbox.navigation.coordination.scope.presenter.PresentersNavigationContextAppBased
import com.mapbox.navigation.coordination.scope.presenter.PresentersScreenContext
import com.mapbox.navigation.coordination.scope.presenter.map.indicator.LocationIndicator3DConfig
import com.mapbox.navigation.coordination.scope.presenter.map.routeline.VanishingRouteLineStyle
import com.mapbox.navigation.coordination.scope.presenter.store.NavigationDefinitionQuality
import com.mapbox.navigation.coordinator.fullhd.HD_FULL
import com.mapbox.navigation.coordinator.fullhd.hdFull
import com.mapbox.navigation.coordinator.fullhd.hdFullZoomThreshold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Coordination layer setup shared by the phone ([com.mapbox.navigation.examples.androidauto.app.MainActivity])
 * and the 3D lanes car screen ([Lanes3dNavigationScreen]).
 */
internal object Lanes3dCoordination {

    /**
     * One navigation context per MapboxNavigation, shared by every screen, as recommended by the
     * coordination guide: HD data is then processed once for both the phone and the car.
     * The app-based context follows [com.mapbox.navigation.core.lifecycle.MapboxNavigationApp]
     * and lives as long as the process.
     */
    val navigationContext: PresentersNavigationContextAppBased by lazy {
        PresentersNavigationContext.create()
    }

    /**
     * Creates a [NavigationPresenter] for one screen. The presenter draws the route line, the
     * location indicator and the 3D lanes, and drives the camera of the screen's map.
     *
     * HD Full needs vehicle sensor data (`HdFullSensorDataProvider`), which a phone does not
     * have, so navigation runs in HD Lite with lane level guidance enabled. The quality falls
     * back to SD without HD coverage or when the camera is zoomed out past the thresholds.
     */
    fun createNavigationPresenter(screenContext: PresentersScreenContext): NavigationPresenter =
        NavigationPresenter.create(screenContext, navigationContext) {
            navigationQuality(NavigationDefinitionQuality.HD_FULL)
            // Zooms match the Navigation SDK QA app. HD is only shown when the camera zooms past
            // the thresholds, so the following camera must zoom in that far.
            camera {
                hdFullZoomThreshold(HD_FULL_MIN_ZOOM)
                hdLiteZoomThreshold(HD_LITE_MIN_ZOOM)
                following {
                    minZoom(SD_MIN_ZOOM)
                    maxZoom(SD_MAX_ZOOM)
                    hdLite {
                        minZoom(HD_LITE_MIN_ZOOM)
                        maxZoom(HD_LITE_MAX_ZOOM)
                    }
                    hdFull {
                        minZoom(HD_FULL_MIN_ZOOM)
                        maxZoom(HD_FULL_MAX_ZOOM)
                        defaultPitch(HD_FULL_PITCH)
                    }
                }
            }
            // Lane level guidance (the 3D lanes) is off in HD Lite by default.
            laneLevelGuidance {
                enabledInHdLite(true)
            }
            // Vanishing route line: hide the part of the route that was already driven.
            // TRANSPARENT maps to the native "traveled route not visible" style, while
            // VANISHING_DISABLED (the default) keeps the traveled part as a copy of the route.
            routeLine {
                vanishingRouteLineStyle(VanishingRouteLineStyle.TRAVELED_COLORS)
            }
            // Each quality has its own puck: by default a 2D puck in SD and a blue 3D model in
            // HD Lite. The quality switches often (zoom thresholds, camera transitions, HD
            // coverage), which made the puck flip between the two. Use the HD Lite 3D model in
            // SD as well so the puck looks the same in both.
            locationIndicator {
                sd(LocationIndicator3DConfig.Builder().build())
            }
        }

    /**
     * Logs which quality is active and why, e.g. no HD coverage or no active route.
     */
    fun NavigationPresenter.logQuality(scope: CoroutineScope, tag: String): Job = scope.launch {
        state
            .map {
                "quality=${it.navDefinitionQuality.displayName()}, " +
                    "possible=${it.possibleNavDefinitionQuality.displayName()}, " +
                    "hdCoverage=${it.hdCoverageAvailable}, " +
                    "activeGuidance=${it.routesInfo != null}"
            }
            .distinctUntilChanged()
            .collect { logI(tag, it) }
    }

    private fun NavigationDefinitionQuality.displayName(): String = when (this) {
        NavigationDefinitionQuality.HD_FULL -> "HD_FULL"
        NavigationDefinitionQuality.HD_LITE -> "HD_LITE"
        NavigationDefinitionQuality.SD -> "SD"
        else -> toString()
    }

    private const val SD_MIN_ZOOM = 12.5
    private const val SD_MAX_ZOOM = 16.35
    private const val HD_LITE_MIN_ZOOM = 16.35
    private const val HD_LITE_MAX_ZOOM = 17.99
    private const val HD_FULL_MIN_ZOOM = 19.5
    private const val HD_FULL_MAX_ZOOM = 20.0
    private const val HD_FULL_PITCH = 60.0
}
