# Roadmap

What's done, and what might come next. Nothing here is a promise.

## Done (2.x, native Android)

- Native Kotlin + Jetpack Compose app; the Flutter app (1.x) has been retired.
- Offline-first list with two-way Home Assistant to-do sync.
- Route planning with opening hours, perishables and store preferences.
- Street map (MapLibre + OpenFreeMap) with stores, arrival rings and the route.
- Location picker on the map for stores and home.
- Two-ring geofence that opens the in-store view; learned aisle order per store.
- Encrypted Home Assistant token; cleartext only to local addresses.
- JSON backup and restore; sample data only when asked for.

## Next

- **Import from the 1.x Flutter app.** It used a different app id, so 2.x installs
  alongside it instead of upgrading. A one-off "export" build of 1.x, or reading
  its database from a backup, would let old lists move over.
- **Background arrival detection.** Today the geofence only runs while the app is
  open with Live GPS on. A foreground service (with a visible notification) would
  let arrival work with the phone in your pocket.
- **Search for a store by name on the map** (Nominatim or Photon), instead of only
  tapping its position.
- **Better routes for long lists.** Lists over 12 tasks use a greedy pass; a
  local-search step (e.g. 2-opt / relocate) on top of it would close much of the
  gap to optimal.
- **Several Home Assistant lists.**
- **Instrumented UI tests** on an emulator in CI.

## Not planned

- A cloud account or server of our own. Your data stays on your phone and, if you
  connect it, your Home Assistant.
