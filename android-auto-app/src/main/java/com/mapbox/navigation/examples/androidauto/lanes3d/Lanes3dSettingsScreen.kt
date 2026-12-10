package com.mapbox.navigation.examples.androidauto.lanes3d

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.trip.session.TripSessionState
import com.mapbox.navigation.examples.androidauto.R
import kotlinx.coroutines.launch

/**
 * Settings of the 3D lanes session. Holds the SIMULATION toggle ([Lanes3dSimulation]).
 * The back button pops it back to [Lanes3dNavigationScreen].
 */
internal class Lanes3dSettingsScreen(carContext: CarContext) : Screen(carContext) {

    init {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Lanes3dSimulation.enabled.collect { invalidate() }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val simulationRow = Row.Builder()
            .setTitle(carContext.getString(R.string.lanes3d_settings_simulation))
            .addText(carContext.getString(R.string.lanes3d_settings_simulation_description))
            .setToggle(
                Toggle.Builder { enabled -> onSimulationToggled(enabled) }
                    .setChecked(Lanes3dSimulation.enabled.value)
                    .build(),
            )
            .build()
        return ListTemplate.Builder()
            .setTitle(carContext.getString(R.string.lanes3d_settings_title))
            .setHeaderAction(Action.BACK)
            .setSingleList(ItemList.Builder().addItem(simulationRow).build())
            .build()
    }

    private fun onSimulationToggled(enabled: Boolean) {
        Lanes3dSimulation.setEnabled(enabled)
        val isTripSessionStarted =
            MapboxNavigationApp.current()?.getTripSessionState() == TripSessionState.STARTED
        if (enabled && !isTripSessionStarted) {
            // Toggling never starts a (billed) trip session; Start does.
            CarToast.makeText(carContext, R.string.lanes3d_settings_simulation_tap_start, CarToast.LENGTH_LONG)
                .show()
        }
    }
}
