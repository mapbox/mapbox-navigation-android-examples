package com.mapbox.navigation.examples.androidauto.lanes3d

import androidx.car.app.CarContext
import com.mapbox.bindgen.Value
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.extension.androidauto.MapboxCarMapObserver
import com.mapbox.maps.extension.androidauto.MapboxCarMapSurface
import com.mapbox.maps.logW

/**
 * Loads the map style of the 3D lanes session and keeps its light preset in sync with the car's
 * day/night mode.
 *
 * 3D lanes (HD Full) need an HD-compatible style. [HD_STYLE_URI] is the HD roads style the
 * Navigation SDK QA app uses for HD Full with the default HD tiles.
 *
 * The style imports Mapbox Standard as `basemap`, so the Standard light preset applies to it.
 */
internal class Lanes3dMapStyle : MapboxCarMapObserver {

    private var mapboxCarMapSurface: MapboxCarMapSurface? = null

    override fun onAttached(mapboxCarMapSurface: MapboxCarMapSurface) {
        this.mapboxCarMapSurface = mapboxCarMapSurface
        val carContext = mapboxCarMapSurface.carContext
        mapboxCarMapSurface.mapSurface.mapboxMap.loadStyle(HD_STYLE_URI) {
            applyLightPreset(carContext, mapboxCarMapSurface.mapSurface.mapboxMap)
        }
    }

    override fun onDetached(mapboxCarMapSurface: MapboxCarMapSurface) {
        this.mapboxCarMapSurface = null
    }

    /** Call from [androidx.car.app.Session.onCarConfigurationChanged]. */
    fun onCarConfigurationChanged() {
        val surface = mapboxCarMapSurface ?: return
        applyLightPreset(surface.carContext, surface.mapSurface.mapboxMap)
    }

    private fun applyLightPreset(carContext: CarContext, mapboxMap: MapboxMap) {
        if (!mapboxMap.isStyleLoaded()) return
        val preset = if (carContext.isDarkMode) LIGHT_PRESET_NIGHT else LIGHT_PRESET_DAY
        val result = mapboxMap.setStyleImportConfigProperty(
            BASEMAP_IMPORT_ID,
            LIGHT_PRESET_PROPERTY,
            Value.valueOf(preset),
        )
        result.error?.let { logW(TAG, "Unable to set $LIGHT_PRESET_PROPERTY=$preset: $it") }
    }

    companion object {
        const val HD_STYLE_URI = "mapbox://styles/mapbox-3dln/hd-roads-3dln-style"

        private const val TAG = "Lanes3dMapStyle"
        private const val BASEMAP_IMPORT_ID = "basemap"
        private const val LIGHT_PRESET_PROPERTY = "lightPreset"
        private const val LIGHT_PRESET_DAY = "day"
        private const val LIGHT_PRESET_NIGHT = "night"
    }
}
