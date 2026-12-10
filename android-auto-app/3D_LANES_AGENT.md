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
- **Do not create a navigation context per screen.** The app-based context registers with
  `MapboxNavigationApp` and is only released by `destroy()`. A per-screen context without `destroy()`
  leaks.
- **Remove the old route line, puck and camera from a migrated screen.** For example, the
  `MbxRouteLineView ... Vanishing point state is disabled` log spam came from the old phone route
  line's puck listener, not from the coordination layer.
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
- `Lanes3dNavigationScreen` uses `NavigationTemplate` with an action strip only (Start / Overview /
  Recenter / Stop). It observes `TripSessionStateObserver` and `RoutesObserver` through a
  `MapboxNavigationObserver` and calls `invalidate()` on changes.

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
