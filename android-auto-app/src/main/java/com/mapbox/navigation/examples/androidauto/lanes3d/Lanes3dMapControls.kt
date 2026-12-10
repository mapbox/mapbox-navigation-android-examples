package com.mapbox.navigation.examples.androidauto.lanes3d

import androidx.annotation.DrawableRes
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.extension.androidauto.DefaultMapboxCarMapGestureHandler
import com.mapbox.maps.extension.androidauto.MapboxCarMapGestureHandler
import com.mapbox.maps.extension.androidauto.MapboxCarMapSurface
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.camera
import com.mapbox.navigation.coordination.scope.presenter.NavigationPresenter
import com.mapbox.navigation.coordination.scope.presenter.PresentersScreenContext
import com.mapbox.navigation.coordination.scope.presenter.map.CameraMode
import kotlinx.coroutines.launch
import com.mapbox.navigation.ui.androidauto.R as AutoR

/**
 * Map controls for the 3D lanes screen: the same map action strip as the main car session
 * (pan, recenter / overview, zoom in, zoom out) plus pan and pinch gestures.
 *
 * The coordination layer owns the camera while the presenter camera is active. Car gestures move
 * the camera directly (not through the MapView gestures plugin), so the coordination layer would
 * not notice them and would move the camera back. Every manual camera change therefore
 * deactivates the presenter camera first, and Recenter / Overview activate it again.
 */
internal class Lanes3dMapControls(
    private val screen: Screen,
    private val screenContext: PresentersScreenContext,
    private val presenter: NavigationPresenter,
) {

    private var mapView: MapView? = null

    @CameraMode.Type
    private var cameraMode: Int = CameraMode.NAVIGATION

    /** True while the coordination layer drives the camera. */
    private val isPresenterCameraActive: Boolean
        get() = screenContext.camera.activeCamera.value === presenter.camera

    /** Gestures coming from the car screen (touch screen, touchpad or rotary controller). */
    val gestureHandler: MapboxCarMapGestureHandler = object : DefaultMapboxCarMapGestureHandler() {
        override fun onScroll(
            mapboxCarMapSurface: MapboxCarMapSurface,
            visibleCenter: ScreenCoordinate,
            distanceX: Float,
            distanceY: Float,
        ) {
            releaseCamera()
            super.onScroll(mapboxCarMapSurface, visibleCenter, distanceX, distanceY)
        }

        override fun onScale(
            mapboxCarMapSurface: MapboxCarMapSurface,
            focusX: Float,
            focusY: Float,
            scaleFactor: Float,
        ) {
            releaseCamera()
            super.onScale(mapboxCarMapSurface, focusX, focusY, scaleFactor)
        }
    }

    init {
        screen.lifecycleScope.launch {
            screen.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Show Recenter as soon as the presenter camera stops driving the map.
                screenContext.camera.activeCamera.collect { screen.invalidate() }
            }
        }
    }

    fun onMapAttached(mapView: MapView) {
        this.mapView = mapView
        follow(cameraMode)
    }

    fun onMapDetached() {
        mapView = null
    }

    /**
     * Recenters on the puck: hands the camera back to the coordination layer in NAVIGATION
     * (following) mode, which zooms to the following zoom range of the current quality.
     */
    fun recenter() {
        follow(CameraMode.NAVIGATION)
    }

    /** Called when the routes are cleared: the route overview has nothing to show. */
    fun onRoutesCleared() {
        if (cameraMode == CameraMode.ROUTE_OVERVIEW) follow(CameraMode.NAVIGATION)
    }

    /**
     * Builds the map action strip. Like the main session it holds at most four actions:
     * pan, recenter or overview, zoom in and zoom out.
     */
    fun buildMapActionStrip(hasRoutes: Boolean): ActionStrip {
        val builder = ActionStrip.Builder()
            .addAction(
                Action.Builder(Action.PAN)
                    .setIcon(icon(AutoR.drawable.ic_recenter_24))
                    .build(),
            )
        when {
            !isPresenterCameraActive || cameraMode == CameraMode.ROUTE_OVERVIEW ->
                builder.addAction(cameraAction(AutoR.drawable.ic_recenter_24, CameraMode.NAVIGATION))
            hasRoutes ->
                builder.addAction(cameraAction(AutoR.drawable.ic_route_overview, CameraMode.ROUTE_OVERVIEW))
        }
        return builder
            .addAction(zoomAction(AutoR.drawable.ic_zoom_in_24, ZOOM_ACTION_DELTA))
            .addAction(zoomAction(AutoR.drawable.ic_zoom_out_24, -ZOOM_ACTION_DELTA))
            .build()
    }

    private fun cameraAction(@DrawableRes iconId: Int, @CameraMode.Type mode: Int): Action =
        Action.Builder()
            .setIcon(icon(iconId))
            .setOnClickListener { follow(mode) }
            .build()

    private fun zoomAction(@DrawableRes iconId: Int, delta: Double): Action =
        Action.Builder()
            .setIcon(icon(iconId))
            .setOnClickListener { zoomBy(delta) }
            .build()

    private fun icon(@DrawableRes iconId: Int): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(screen.carContext, iconId)).build()

    /** Hands the camera back to the coordination layer in the given mode. */
    private fun follow(@CameraMode.Type mode: Int) {
        cameraMode = mode
        presenter.camera.setMode(mode)
        if (!isPresenterCameraActive) {
            screenContext.camera.activateCamera(presenter.camera)
        }
        screen.invalidate()
    }

    /** Takes the camera from the coordination layer so a manual change is not overridden. */
    private fun releaseCamera() {
        if (isPresenterCameraActive) {
            screenContext.camera.deactivateCurrentCamera()
        }
    }

    private fun zoomBy(delta: Double) {
        // Before the map is attached a zoom has no effect, so keep the presenter camera.
        val mapView = mapView ?: return
        releaseCamera()
        val toZoom = (mapView.mapboxMap.cameraState.zoom + delta).coerceIn(MIN_ZOOM, MAX_ZOOM)
        mapView.camera.easeTo(
            CameraOptions.Builder().zoom(toZoom).build(),
            MapAnimationOptions.mapAnimationOptions { duration(ZOOM_ANIMATION_DURATION_MS) },
        )
    }

    private companion object {
        // Same zoom step and limits as the Android Auto components camera.
        private const val ZOOM_ACTION_DELTA = 0.5
        private const val MIN_ZOOM = 6.0
        private const val MAX_ZOOM = 20.0
        private const val ZOOM_ANIMATION_DURATION_MS = 300L
    }
}
