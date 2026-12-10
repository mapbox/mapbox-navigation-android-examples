package com.mapbox.navigation.examples.androidauto.lanes3d

import android.content.Intent
import android.content.res.Configuration
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import com.mapbox.android.core.permissions.PermissionsManager
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.extension.androidauto.MapboxCarMap
import com.mapbox.maps.extension.androidauto.MapboxCarMapType
import com.mapbox.maps.extension.androidauto.mapboxMapInstaller
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.ui.androidauto.map.logo.CarLogoRenderer

/**
 * A custom Android Auto session showcasing the experimental 3D lanes (HD Lite) navigation.
 *
 * Unlike [com.mapbox.navigation.examples.androidauto.car.MainCarSession], it does not use the
 * Mapbox Android Auto components. The car map runs in [MapboxCarMapType.MAP_VIEW] mode, which
 * renders a regular [com.mapbox.maps.MapView] on the car surface. The coordination layer needs a
 * [com.mapbox.maps.MapView] to draw the route line, the 3D location indicator and the lanes.
 *
 * Screens:
 * - [Lanes3dLocationScreen] asks for the location permission.
 * - [Lanes3dNavigationScreen] shows the map driven by the coordination layer.
 */
@OptIn(MapboxExperimental::class)
class Lanes3dCarSession : Session() {

    private val mapStyle = Lanes3dMapStyle()

    // MAP_VIEW requires textureView = false and the lifecycle plugin, both of which are defaults
    // of MapInitOptions. Ornament plugins (logo, compass, ...) are removed by MapboxCarMap, so
    // the Mapbox logo is drawn as a car map widget by CarLogoRenderer. It sits in the bottom
    // right corner of the visible area, clear of the car UI.
    // styleUri = null skips the default style; Lanes3dMapStyle loads the configured one.
    private val mapboxCarMap: MapboxCarMap = mapboxMapInstaller(MapboxCarMap(MapboxCarMapType.MAP_VIEW))
        .onCreated(mapStyle)
        .onResumed(CarLogoRenderer())
        .install { carContext -> MapInitOptions(context = carContext, styleUri = null) }

    init {
        // Keep MapboxNavigation alive while the car is connected, even if the phone app is closed.
        MapboxNavigationApp.attach(this)
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        // Switch between the day and night light presets with the car's dark mode.
        mapStyle.onCarConfigurationChanged()
    }

    override fun onCreateScreen(intent: Intent): Screen {
        val navigationScreen = Lanes3dNavigationScreen(carContext, mapboxCarMap)
        if (PermissionsManager.areLocationPermissionsGranted(carContext)) {
            return navigationScreen
        }
        // The navigation screen stays at the bottom of the stack; the permission screen pops
        // itself once the permission is granted.
        carContext.getCarService(ScreenManager::class.java).push(navigationScreen)
        return Lanes3dLocationScreen(carContext)
    }
}
