# Errands — Jetpack Compose rewrite

Native Android rewrite of the Flutter app in the repo root: same engine, new Material 3 UI.

- **Kotlin + Jetpack Compose**, Material 3 with wallpaper colours (Android 12+), light/dark/pure-black themes, Outfit display type.
- **Room** database, **OkHttp** WebSocket client for Home Assistant, platform `LocationManager` (no Play Services).
- Ported 1:1 from Dart: LWW-HLC offline sync queue, VRPTW label-setting solver (thermal decay, opening hours, pins, relaxation), dual-ring hysteresis geofence with Kalman filter, learned aisle order (net DAG + feedback arc set + Kahn).

## Build

Needs JDK 17+ and the Android SDK (platform `android-37.2`).

```bash
cd compose
./gradlew testDebugUnitTest      # JVM tests for solver, layout learning, geofence, HLC, ...
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
```

Release signing reads `compose/key.properties` (git-ignored: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`); without it the debug key is used.

Package id is `com.oplist.errands`, so it installs alongside the Flutter app (`com.oplist.op_list`) rather than replacing it.
