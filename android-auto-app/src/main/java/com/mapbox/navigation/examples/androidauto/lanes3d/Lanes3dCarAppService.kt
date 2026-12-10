package com.mapbox.navigation.examples.androidauto.lanes3d

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import com.mapbox.navigation.examples.androidauto.BuildConfig

/**
 * Entry point for the experimental 3D lanes Android Auto experience.
 *
 * It is declared as a separate car app service, so Android Auto shows it as its own app next to
 * the existing [com.mapbox.navigation.examples.androidauto.car.MainCarAppService].
 */
class Lanes3dCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        if (BuildConfig.DEBUG) {
            // Allows the Desktop Head Unit and any other development host.
            return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        }
        return HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()
    }

    override fun onCreateSession(): Session = Lanes3dCarSession()
}
