package com.mapbox.navigation.examples.androidauto

import android.app.Application
import com.mapbox.navigation.base.ExperimentalMapboxNavigationAPI
import com.mapbox.navigation.base.options.DeviceProfile
import com.mapbox.navigation.base.options.DomainTilesOptions
import com.mapbox.navigation.base.options.NavigationOptions
import com.mapbox.navigation.base.options.RoutingTilesOptions
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.examples.androidauto.lanes3d.Lanes3dNavigationConfig

class ExampleApplication : Application() {

    @OptIn(ExperimentalMapboxNavigationAPI::class)
    override fun onCreate() {
        super.onCreate()

        // Setup MapboxNavigation. The access token is picked up automatically from
        // mapbox_access_token.xml via the com.mapbox.maps.token Gradle plugin.
        //
        // MapboxNavigation is shared by the phone app and both Android Auto sessions. The HD
        // config and HD tiles are needed by the experimental 3D lanes session
        // (lanes3d.Lanes3dCarSession) for HD map matching. Without HD coverage, navigation falls
        // back to regular (SD) behavior.
        MapboxNavigationApp.setup(
            NavigationOptions.Builder(applicationContext)
                .deviceProfile(
                    DeviceProfile.Builder()
                        .customConfig(Lanes3dNavigationConfig.HD_FULL_CUSTOM_CONFIG)
                        .build(),
                )
                .routingTilesOptions(
                    RoutingTilesOptions.Builder()
                        .hdTilesOptions(DomainTilesOptions.defaultHdTilesOptions())
                        .build(),
                )
                .build()
        ).attachAllActivities(this)
    }
}
