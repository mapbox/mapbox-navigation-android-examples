# 3D lanes navigation (experimental)

This app has a second Android Auto app, **"AA-app 3D lanes"**. It shows navigation with 3D,
lane-level roads. The phone screen (`MainActivity`) shows the same 3D lanes.

The regular Android Auto app ("AA-app") is unchanged.

## How it works

You need three things to see 3D lanes:

### 1. The car map must run in MapView mode

By default, the Android Auto map draws straight onto the car screen. That mode cannot show
3D lanes. The 3D lanes session switches the car map to **MapView mode**:

```kotlin
MapboxCarMap(MapboxCarMapType.MAP_VIEW)
```

The car screen then gets a regular `MapView`, the same kind of map the phone uses.

### 2. The map must use the 3D lanes style

3D lanes need a special HD map style. Both the car and the phone load:

```
mapbox://styles/mapbox-3dln/hd-roads-3dln-style
```

The day/night mode of the car switches the style's light preset.

### 3. The coordination layer draws the navigation

The **coordination layer** (`coordination-full-hd`) draws the route, the vehicle puck and the
3D lanes, and moves the camera. The app only gives it the map:

```kotlin
screenContext.setMap(mapView)
```

The phone and the car share one coordination setup, so they show the same thing.

On the car, the map buttons work like the main session: pan, zoom in and out, and Recenter or
Overview. Panning or zooming takes the camera away from the coordination layer, and **Recenter**
gives it back.

## Try it

1. Install the app, open it on the phone and grant location permission.
2. Open **"AA-app 3D lanes"** in Android Auto, or use the phone screen.
3. Tap **Start** (car) or **Start free drive** (phone). A trip session starts; this is billed.
4. Long-press the map on the phone to request a route, then tap **Start navigation**.
5. The camera zooms in and the 3D lanes appear.

## Simulation

Your real location probably has no HD coverage, so **SIMULATION** is on by default. When you tap
**Start**, the location jumps to the Golden Gate Bridge (37.80840001116988, -122.47671557148566),
and a route is driven automatically. To use the app default instead, turn it off in **Settings**
(gear icon) on the car screen.

## Why don't I see 3D lanes?

Filter logcat for `Lanes3dNavigationScreen` (car) or `MainActivity` (phone):

```
quality=HD_LITE, possible=HD_LITE, hdCoverage=true, activeGuidance=true
```

| Log | Meaning |
|---|---|
| `hdCoverage=false` | The location is outside Mapbox HD coverage. |
| `activeGuidance=false` | No route is active. 3D lanes need a route. |
| `quality=SD` | The camera is zoomed out, or HD data is not ready yet. |

The best quality you'll get is **HD Lite**. The highest level, **HD Full**, needs live sensor data
from the vehicle (lane detection, perception), which a phone doesn't have.

## Requirements

- Navigation SDK `3.37.0-rc.1` / Maps SDK `11.37.0-rc.1` or newer.
- `coordination-full-hd` is a private preview module. Your Mapbox account must have access, and a
  secret token with `Downloads:Read` scope must be set as `MAPBOX_DOWNLOADS_TOKEN` in
  `~/.gradle/gradle.properties`.

For implementation details, see [3D_LANES_AGENT.md](3D_LANES_AGENT.md).
