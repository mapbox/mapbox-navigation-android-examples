package com.mapbox.navigation.examples.androidauto.lanes3d

import android.Manifest
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Template
import com.mapbox.navigation.examples.androidauto.R

/**
 * Asks for the location permission, which the 3D lanes navigation needs to show the vehicle
 * position. Pops itself when the permission is granted, revealing [Lanes3dNavigationScreen].
 */
internal class Lanes3dLocationScreen(carContext: CarContext) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val grantAction = Action.Builder()
            .setTitle(carContext.getString(R.string.lanes3d_location_grant))
            .setFlags(Action.FLAG_PRIMARY)
            // The permission dialog is shown on the phone, so only allow it while parked.
            .setOnClickListener(ParkedOnlyOnClickListener.create { requestLocationPermission() })
            .build()
        return MessageTemplate.Builder(carContext.getString(R.string.lanes3d_location_message))
            .setTitle(carContext.getString(R.string.lanes3d_location_title))
            .setHeaderAction(Action.APP_ICON)
            .addAction(grantAction)
            .build()
    }

    private fun requestLocationPermission() {
        val permissions = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        carContext.requestPermissions(permissions) { granted, _ ->
            if (granted.contains(Manifest.permission.ACCESS_FINE_LOCATION)) {
                screenManager.pop()
            } else {
                CarToast.makeText(
                    carContext,
                    R.string.lanes3d_location_denied,
                    CarToast.LENGTH_LONG,
                ).show()
            }
        }
    }
}
