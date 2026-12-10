# 3D lanes on Android Auto: implementation guide for agents

Reference for reimplementing the 3D lanes (HD) navigation of this module in another app.
The human-facing summary is [3D_LANES.md](3D_LANES.md).

Reference code: `src/main/java/com/mapbox/navigation/examples/androidauto/lanes3d/` and
`app/MainActivity.kt`.

## The three hard requirements

1. **The car map must use `MapboxCarMapType.MAP_VIEW`.** The coordination layer only accepts a
   `MapView` (`PresentersScreenContext.setMap(MapView?)`). The default `MAP_SURFACE` mode exposes only
   a `MapSurface`, so the coordination layer cannot attach. `MAP_VIEW` renders a real `MapView` onto
   the car surface through a `VirtualDisplay` + `Presentation` (available since Maps
   `11.37.0-rc.1`).
2. **The map must load an HD (3D lanes) style:** `mapbox://styles/mapbox-3dln/hd-roads-3dln-style`.
   It matches the default HD tiles (`DomainTilesOptions.defaultHdTilesOptions()`). With a regular style
   (e.g. Standard), 3D lanes do not render even when HD quality is active.
3. **The coordination layer must draw the route line, the puck and the camera.** Do not also use
   `MapboxRouteLineApi/View`, `NavigationLocationProvider` + `LocationPuck`, or `NavigationCamera` on
   the same map. They conflict with the presenter.

## Dependencies and versions

```groovy
implementation("com.mapbox.navigationcore:android-ndk27:3.37.0-rc.1")
implementation("com.mapbox.navigationcore:coordination-full-hd-ndk27:3.37.0-rc.1") // pulls coordination-ndk27 + navsdk-hd
// Maps 11.37.0-rc.1 (incl. maps-androidauto) comes transitively and is the minimum for MAP_VIEW.
```

`coordination-full-hd` is **private preview**. The Mapbox maven repo needs basic auth. Add
credentials only when the token exists, so other modules keep building (root `build.gradle`):

```groovy
maven {
    url 'https://api.mapbox.com/downloads/v2/releases/maven'
    def downloadsToken = project.findProperty('MAPBOX_DOWNLOADS_TOKEN')
    if (downloadsToken) {
        authentication { basic(BasicAuthentication) }
        credentials { username = 'mapbox'; password = downloadsToken }
    }
}
```

## NavigationOptions (HD map matching)

HD needs a custom navigator config and HD tiles on `NavigationOptions` (not on the presenter).
See `ExampleApplication.kt` and `Lanes3dNavigationConfig.HD_FULL_CUSTOM_CONFIG` (JSON copied from
the Coordination HD Full guide). Opt in to `ExperimentalMapboxNavigationAPI`.

```kotlin
NavigationOptions.Builder(context)
    .deviceProfile(DeviceProfile.Builder().customConfig(HD_FULL_CUSTOM_CONFIG).build())
    .routingTilesOptions(
        RoutingTilesOptions.Builder()
            .hdTilesOptions(DomainTilesOptions.defaultHdTilesOptions())
            .build(),
    )
    .build()
```

`MapboxNavigationApp` is global, so this affects every screen in the app. Verify it in logcat:
`[Navigator config] ... custom: {"navigation":{..."hd":{"enabled":true...`.

## Car map in MAP_VIEW mode

```kotlin
private val mapStyle = Lanes3dMapStyle()
private val mapboxCarMap = mapboxMapInstaller(MapboxCarMap(MapboxCarMapType.MAP_VIEW))
    .onCreated(mapStyle)
    .install { carContext -> MapInitOptions(context = carContext, styleUri = null) }
```

- Needs `@OptIn(MapboxExperimental::class)`.
- `MAP_VIEW` requires `MapInitOptions.textureView = false` and the lifecycle plugin in `plugins`.
  Both are defaults; `setup()` throws `IllegalArgumentException` otherwise.
- MapboxCarMap strips the ornament plugins (compass, logo, attribution, scale bar).
- `styleUri = null` stops the MapView from loading the default style before the HD style.
- The `MapView` is `MapboxCarMapSurface.mapView` (null in `MAP_SURFACE` mode). It becomes
  available in `MapboxCarMapObserver.onAttached`. Observers get `onDetached` **before** the map is
  destroyed.

## Style

`Lanes3dMapStyle` (a `MapboxCarMapObserver`) calls `mapboxMap.loadStyle(HD_STYLE_URI)` in
`onAttached`. It sets day/night with
`setStyleImportConfigProperty("basemap", "lightPreset", "day"|"night")` from `carContext.isDarkMode`,
on load and in `Session.onCarConfigurationChanged`. The HD style imports Standard as `basemap`.

On the phone (Compose): `MapboxMap(style = { MapStyle(style = Lanes3dMapStyle.HD_STYLE_URI) })`.

## Coordination layer

Shared setup: `Lanes3dCoordination.kt`.

```kotlin
// ONE app-based navigation context per process, shared by phone + car (as the guide recommends).
val navigationContext: PresentersNavigationContextAppBased by lazy { PresentersNavigationContext.create() }

// ONE screen context + presenter per screen/map.
val screenContext = PresentersScreenContext.create()
val presenter = NavigationPresenter.create(screenContext, navigationContext) {
    navigationQuality(NavigationDefinitionQuality.HD_FULL) // import com.mapbox.navigation.coordinator.fullhd.HD_FULL
    camera {
        hdFullZoomThreshold(19.5) // fullhd extension
        hdLiteZoomThreshold(16.35)
        following {
            minZoom(10.5); maxZoom(16.35)
            hdLite { minZoom(16.35); maxZoom(17.99) }
            hdFull { minZoom(19.5); maxZoom(20.0); defaultPitch(60.0) } // fullhd extension
        }
    }
    laneLevelGuidance { enabledInHdLite(true) }
}
```

Wiring:

- When the map is ready, call `screenContext.setMap(mapView)` and then
  `screenContext.camera.activateCamera(presenter.camera)`. On the car this happens in
  `MapboxCarMapObserver.onAttached`; on Compose, in `DisposableMapEffect`.
- When the map goes away, call `screenContext.setMap(null)`. This is **mandatory** (otherwise it
  leaks). On the car this happens in `onDetached`; on Compose, in `onDispose`.
- When the screen is destroyed, call `presenter.destroy()`.
- Routes, locations and progress need no wiring. The presenter reads them from `MapboxNavigation`.
- Camera modes: `presenter.camera.setMode(CameraMode.NAVIGATION | CameraMode.ROUTE_OVERVIEW)`.
  Only one camera is active per screen context.
- Padding: `presenter.configure { camera { following { padding(edgeInsets) }; routeOverview { padding(edgeInsets) } } }`.
  On the car, feed it from `MapboxCarMapObserver.onVisibleAreaChanged`.
- Route preview (phone): `RoutesPreviewPresenter.create(navigationContext, screenContext)`, then
  `setRoutes(previewRoutes)` and `activateCamera(previewPresenter.camera)`. It does **not** read
  `MapboxNavigation.getRoutesPreview()`; pass the routes explicitly. Clear it with `setRoutes(emptyList())`
  and activate the navigation presenter's camera again when guidance starts.

## Critical gotchas (learned the hard way)

- **HD only activates above a zoom threshold.** The default following zoom stays below it, so the
  map stays in SD and shows no lanes. The thresholds are: hard HD Lite floor 15.0; HD Lite default
  16.35 here; HD Full default 20.0 (19.5 here). Configure the following zooms as above.
- **HD Full needs vehicle sensor data.** `canShowHdFull` requires native HD Full availability, which
  needs an `HdFullSensorDataProvider` registered with
  `navigationContext.setHdFullSensorDataProvider(...)` that provides at least `localizedLaneDataFlow` or
  `perceptionDataFlow`. Without it the SDK logs `HdFullSensorDataProvider is missing` and the
  quality caps at **HD Lite**. A typical source is the vehicle's ADAS/camera stack, or recorded
  sensor data replayed for testing.
- **Lane-level guidance is off in HD Lite by default.** Set `laneLevelGuidance { enabledInHdLite(true) }`
  or no lanes are drawn in HD Lite.
- **HD needs an active route and HD coverage.** Without a route, the quality is at most
  `HdLite.RouteLine`, and `hdCoverageAvailable` must be true.
- **Vanishing route line uses `TRANSPARENT`, not `VANISHING_DISABLED`.** Configure
  `routeLine { vanishingRouteLineStyle(VanishingRouteLineStyle.TRANSPARENT) }` on the
  `NavigationPresenter`. The enum KDoc is misleading. The native mapping is: `TRANSPARENT` →
  traveled part not visible; `VANISHING_DISABLED` (default) → traveled part drawn as a copy of the
  route; `TRAVELED_COLORS` → traveled part drawn in `routeLineTraveledColor`. The default route line
  does not vanish at all.
- **The puck changes with the quality.** By default SD draws a 2D puck and HD Lite a blue 3D
  model, so the puck flips every time the quality switches (zoom thresholds, camera transitions,
  HD fallback). Use the same model in SD with
  `locationIndicator { sd(LocationIndicator3DConfig.Builder().build()) }`.
- **Do not create a navigation context per screen.** The app-based context registers with
  `MapboxNavigationApp` and is only released by `destroy()`. A per-screen context without `destroy()`
  leaks.
- **Remove the old route line, puck and camera from a migrated screen.** For example, the
  `MbxRouteLineView ... Vanishing point state is disabled` log spam came from the old phone route
  line's puck listener, not from the coordination layer.
- **Car gestures and zoom buttons bypass the coordination layer.** `DefaultMapboxCarMapGestureHandler`
  moves the camera directly through `MapboxMap.setCamera`, not through the MapView gestures plugin,
  so the coordination layer doesn't notice and pulls the camera back. Before any manual camera
  change (pan, pinch, zoom +/-), call `screenContext.camera.deactivateCurrentCamera()`. Recenter and
  Overview call `presenter.camera.setMode(...)` and then `activateCamera(presenter.camera)`. Read
  `screenContext.camera.activeCamera` (a `StateFlow`) to decide whether to show Recenter. See
  `Lanes3dMapControls`.
- **Before the trip session starts there is no navigation location**, so the coordination puck
  doesn't show. The phone shows the device puck through `mapView.location` only while
  `!isTripSessionStarted` and disables it afterwards to avoid two pucks. Starting the trip session is
  billed; start it only on an explicit user action.

## Android Auto session structure

- Separate `CarAppService` (`Lanes3dCarAppService`) in the manifest with category
  `androidx.car.app.category.NAVIGATION`. Android Auto lists it as its own app.
- `Lanes3dCarSession` calls `MapboxNavigationApp.attach(this)`, installs the MAP_VIEW car map and
  forwards `onCarConfigurationChanged` to the style.
- `onCreateScreen` pushes `Lanes3dNavigationScreen` and returns `Lanes3dLocationScreen` on top when
  location permission is missing. That screen calls `carContext.requestPermissions(...)` behind a
  `ParkedOnlyOnClickListener` and pops itself once the permission is granted.
- `Lanes3dNavigationScreen` uses `NavigationTemplate` with an action strip (Start / Stop) and a map
  action strip from `Lanes3dMapControls`. The map action strip matches the main session: pan,
  recenter or overview, zoom in, zoom out (four actions at most, icons reused from
  `android-auto-components`). `Lanes3dMapControls.gestureHandler` is set with
  `mapboxCarMap.setGestureHandler(...)` on create and cleared on destroy. The screen observes `TripSessionStateObserver` and `RoutesObserver` through a
  `MapboxNavigationObserver` and calls `invalidate()` on changes.

## Simulation (testing without HD coverage)

`Lanes3dSimulation` (on by default, toggled from `Lanes3dSettingsScreen`) switches the shared trip session to
replay:
- Only **one** `ReplayRouteSession` may be registered. Unregister the app-default one
  (`MainActivity.stopRouteReplay()`) before registering the simulation's one.
- Use `ReplayRouteSessionOptions.locationResetEnabled(false)`, otherwise every replay reset pushes
  the real device location and the puck jumps back.
- Teleport with `navigation.resetTripSession { replayer.clearEvents(); replayer.pushEvents(listOf(ReplayRouteMapper.mapToUpdateLocation(0.0, point))); replayer.play() }`.
  Reset callbacks run in order, so this runs after the reset `ReplayRouteSession` requests on
  attach and isn't cleared by it.
- When the routes are cleared, `ReplayRouteSession` resets with nothing to play; push the last
  simulated location again, the same way.
- `MainActivity.startTripSession` delegates to `Lanes3dSimulation.start` while the toggle is on, so
  the 3D lanes car Start and the phone Start behave the same. The main car session's Start passes
  `ignoreSimulationSetting = true` and keeps the app default. The toggle never starts a trip session itself.

## Debugging

Both screens log the presenter state whenever it changes (`Lanes3dCoordination.logQuality`):

```
quality=HD_LITE, possible=HD_LITE, hdCoverage=true, activeGuidance=true
```

`quality` is the current quality. `possible` ignores zoom and render status; if `possible` is HD
but `quality` is SD, the camera is too far out. The tags are `Lanes3dNavigationScreen` (car) and
`MainActivity` (phone).

## Sources

- Coordination guide: https://docs.mapbox.com/android/navigation/guides/advanced/coordination/
- Coordination HD Full guide: https://docs.mapbox.com/android/navigation/guides/advanced/coordination-hd-full/
