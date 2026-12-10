package com.mapbox.navigation.examples.androidauto.lanes3d

import android.graphics.Rect
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.mapbox.android.core.permissions.PermissionsManager
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.extension.androidauto.MapboxCarMap
import com.mapbox.maps.extension.androidauto.MapboxCarMapObserver
import com.mapbox.maps.extension.androidauto.MapboxCarMapSurface
import com.mapbox.maps.logW
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.coordination.scope.presenter.NavigationPresenter
import com.mapbox.navigation.coordination.scope.presenter.PresentersScreenContext
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.trip.session.TripSessionState
import com.mapbox.navigation.core.trip.session.TripSessionStateObserver
import com.mapbox.navigation.examples.androidauto.R
import com.mapbox.navigation.examples.androidauto.app.MainActivity
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dCoordination.logQuality
import com.mapbox.navigation.ui.androidauto.R as AutoR

/**
 * The navigation screen of the 3D lanes session.
 *
 * The route line, the location indicator and the camera are all managed by the coordination
 * layer ([NavigationPresenter]); this screen only hands it the car [com.mapbox.maps.MapView] and
 * exposes a few actions. Map controls (pan, zoom, recenter / overview) live in [Lanes3dMapControls]. Routes come from [MapboxNavigation], so a route requested on the phone
 * is shown on the car as well.
 *
 * See [Lanes3dCoordination.createNavigationPresenter] for the HD configuration.
 */
@OptIn(MapboxExperimental::class)
internal class Lanes3dNavigationScreen(
    carContext: CarContext,
    private val mapboxCarMap: MapboxCarMap,
) : Screen(carContext) {

    private val screenContext: PresentersScreenContext = PresentersScreenContext.create()

    // The navigation context is shared with the phone screen (MainActivity).
    private val presenter: NavigationPresenter =
        Lanes3dCoordination.createNavigationPresenter(screenContext)

    // Pan, zoom and recenter / overview, like the main car session.
    private val mapControls = Lanes3dMapControls(this, screenContext, presenter)

    private var isTripSessionStarted = false
    private var hasRoutes = false

    private val carMapObserver = object : MapboxCarMapObserver {
        override fun onAttached(mapboxCarMapSurface: MapboxCarMapSurface) {
            val mapView = mapboxCarMapSurface.mapView
            if (mapView == null) {
                logW(TAG, "MapboxCarMap must use MapboxCarMapType.MAP_VIEW for coordination")
                return
            }
            screenContext.setMap(mapView)
            mapControls.onMapAttached(mapView)
        }

        override fun onDetached(mapboxCarMapSurface: MapboxCarMapSurface) {
            // Release the map, otherwise the coordination layer would leak the destroyed view.
            mapControls.onMapDetached()
            screenContext.setMap(null)
        }

        override fun onVisibleAreaChanged(visibleArea: Rect, edgeInsets: EdgeInsets) {
            // Keep the puck and the route clear of the car UI (action strip, maneuver card).
            // The HD Lite profile does not pick up the SD padding at runtime (its fallback is
            // fixed at zero), so the insets must be set for HD Lite explicitly.
            presenter.configure {
                camera {
                    following {
                        padding(edgeInsets)
                    }
                    routeOverview { padding(edgeInsets) }
                }
            }
        }
    }

    private val tripSessionStateObserver = TripSessionStateObserver { state ->
        isTripSessionStarted = state == TripSessionState.STARTED
        invalidate()
    }

    private val routesObserver = RoutesObserver { result ->
        hasRoutes = result.navigationRoutes.isNotEmpty()
        if (!hasRoutes) mapControls.onRoutesCleared()
        invalidate()
    }

    private val navigationObserver = object : MapboxNavigationObserver {
        override fun onAttached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.registerTripSessionStateObserver(tripSessionStateObserver)
            mapboxNavigation.registerRoutesObserver(routesObserver)
        }

        override fun onDetached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.unregisterTripSessionStateObserver(tripSessionStateObserver)
            mapboxNavigation.unregisterRoutesObserver(routesObserver)
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                MapboxNavigationApp.registerObserver(navigationObserver)
                mapboxCarMap.registerObserver(carMapObserver)
                mapboxCarMap.setGestureHandler(mapControls.gestureHandler)
                presenter.logQuality(lifecycleScope, TAG)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                mapboxCarMap.setGestureHandler(null)
                mapboxCarMap.unregisterObserver(carMapObserver)
                MapboxNavigationApp.unregisterObserver(navigationObserver)
                screenContext.setMap(null)
                presenter.destroy()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val actionStrip = ActionStrip.Builder()
        if (!isTripSessionStarted) {
            actionStrip.addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.lanes3d_start_free_drive))
                    .setOnClickListener { startFreeDrive() }
                    .build(),
            )
        }
        if (hasRoutes) {
            actionStrip.addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.lanes3d_stop))
                    .setOnClickListener { stopNavigation() }
                    .build(),
            )
        }
        actionStrip.addAction(
            Action.Builder()
                .setIcon(
                    CarIcon.Builder(
                        IconCompat.createWithResource(carContext, AutoR.drawable.ic_settings_24px),
                    ).build(),
                )
                .setOnClickListener {
                    screenManager.push(Lanes3dSettingsScreen(carContext))
                }
                .build(),
        )
        return NavigationTemplate.Builder()
            .setActionStrip(actionStrip.build())
            .setMapActionStrip(mapControls.buildMapActionStrip(hasRoutes))
            .build()
    }

    private fun startFreeDrive() {
        val navigation = MapboxNavigationApp.current()
        if (navigation == null || !PermissionsManager.areLocationPermissionsGranted(carContext)) {
            CarToast.makeText(carContext, R.string.car_navigation_not_ready, CarToast.LENGTH_LONG).show()
            return
        }
        // Starting a trip session begins billing. Only start in response to this button click.
        MainActivity.startTripSession(navigation)
        // Follow and zoom to the puck. The presenter camera stays active, so it moves to the
        // puck as soon as the first location of the new trip session arrives.
        mapControls.recenter()
    }

    private fun stopNavigation() {
        MapboxNavigationApp.current()?.setNavigationRoutes(emptyList<NavigationRoute>())
    }

    private companion object {
        private const val TAG = "Lanes3dNavigationScreen"
    }
}
