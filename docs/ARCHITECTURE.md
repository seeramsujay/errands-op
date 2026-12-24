# Architecture

How Errands is built. Everything described here is in `app/src/main/java/io/github/seeramsujay/errands/`;
paths below are relative to that folder. Tuning numbers live in `core/Constants.kt`.

The app is one Android module written in Kotlin with Jetpack Compose. It has no
backend. Home Assistant (optional) is the only server it syncs with, and an
OSRM routing server (optional) is the only other one it asks for directions.

```
 UI (Compose screens)
   │  collects StateFlows, calls methods
   ▼
 AppController ── one per process; owns everything below
   ├── Room database (data/)            items, stores, learning, route, sync queue, settings
   ├── MutationEngine + HaClient (sync/) offline queue  ⇄  Home Assistant WebSocket
   ├── VrpSolver + DistanceMatrix        "I'm going out" → route
   ├── GeofenceEngine + LocationService  GPS → arrived / left a store
   └── LayoutLearning                    check-off order → aisle order per store
```

## Data

Room, database `errands.db` (`data/AppDatabase.kt`, entities in `model/Models.kt`).

| Table | What it holds |
|---|---|
| `items` | The list. `humanOrderIndex` is the user's own order and nothing else ever changes it. `haUid` links an item to its Home Assistant counterpart. |
| `stores` | Name, position, arrival radius, opening hours, time usually spent inside, categories sold. |
| `preferences` | How often a category was checked off at each store, which turns into a confidence score. |
| `visits`, `checkoffs`, `layout_edges` | Raw shopping trips and the "category A is picked before B at store S" evidence learned from them. |
| `routes`, `route_stops` | The last planned route. The "Stop n" badges on the list are read from here, not stored on items. |
| `mutations` | Offline queue of edits waiting to reach Home Assistant. |
| `matrix_cache` | Cached travel times between geohash cells. |
| `settings` | Key/value settings. The Home Assistant token is stored encrypted (see Security). |

Nothing is seeded. A fresh install is empty; the sample stores and errands
(`data/SampleData.kt`) only load from Settings → Playground or the first-run card.

**Backup.** Settings → Your data writes a JSON file (`data/Backup.kt`) with items,
stores, preferences, learned layout edges and non-secret settings, and can restore
one. This is also how data moves between phones or app ids. Android's own cloud
backup includes the database too; the token can't be decrypted on another device,
so it has to be entered again.

## Home Assistant sync (`sync/`)

`HaClient` speaks Home Assistant's WebSocket API: `auth`, `todo/item/subscribe` for
live snapshots of one to-do entity, and `call_service` `todo.add_item` /
`update_item` / `remove_item` for changes. It reconnects with exponential backoff
(1 s up to 30 s) and pings to detect dead connections.

`MutationEngine` makes the list work offline:

- Every local edit is written to Room immediately and queued as a mutation
  stamped with a hybrid logical clock (`core/Hlc.kt`). The clock is
  zero-padded so string order equals time order in SQL.
- A newer edit to the same field replaces the queued one, so last writer wins
  per field.
- When connected, the queue drains in clock order. Failed calls are retried up
  to 5 times and then shown as "failed" in Settings, with a Retry button.
- An incoming snapshot never overwrites an item that still has queued edits.
- Order, pins, category and the "keep cold" flag are local only, because Home
  Assistant's to-do model doesn't have them.

**Matching new items to Home Assistant uids.** `add_item` doesn't return the uid
of the item it creates; the uid only shows up in the next snapshot. So an item
records `haCreateSentAt` just before its create is sent (the snapshot can arrive
before the call's reply). When a snapshot contains a uid we don't know, only items
with a sent create can claim it, oldest first, by matching name. An item that's
still waiting offline can never take over a same-named item someone else added in
Home Assistant. Tests: `AdoptionTest` in `src/test`.

## Route planning (`engine/VrpSolver.kt`)

"I'm going out" plans one trip from your live position, or from home if GPS is
off, back to home. There's no default location: with neither set, the app asks
you to set one.

1. **Tasks.** Unchecked items are grouped into tasks. Each task can be served by
   up to 4 candidate stores that sell its category; stores whose learned
   preference trails the favourite by more than 0.35 are dropped.
2. **Travel times** come from `DistanceMatrix.kt`:
   - With a routing server set, it asks the OSRM-compatible `/table` endpoint
     and caches results per geohash-6 cell pair for 7 days.
   - Otherwise it uses straight-line distance × 1.28 at 40 km/h. Missing
     server pairs fall back to the same estimate.
3. **Exact search for ≤ 12 tasks.** A label-setting dynamic program over
   (set of tasks done, current store) picks stores and their order together,
   keeping up to 4 Pareto labels per state. The cost, in seconds, is the sum of:
   - travel time;
   - waiting for a store to open, × 0.5;
   - the time each perishable item is carried until you're home, × 0.5 per item;
   - minus up to 600 s for a confidently preferred store.

   Opening hours are hard limits. Pinned items keep their list order.
4. **More than 12 tasks:** a greedy pass. From the current stop it repeatedly
   goes to the store with the lowest cost per task served. This is fast but not
   optimal, and the route screen says so ("Good route").
5. **Nothing fits the opening hours:** the windows are relaxed, being late costs
   50 per second, and the route is marked "Tight on time".

The result has a status of Optimal, Feasible, Relaxed or Infeasible, plus a short
reason. It's saved to the `routes` table and shown on the Route screen and the map.

## Arriving at a store (`engine/GeofenceEngine.kt`, `engine/LocationService.kt`)

Location comes from the platform `LocationManager` (no Google Play Services),
only while "Live GPS" is switched on.

- Fixes worse than 30 m accuracy are dropped; the rest are smoothed with a
  small Kalman filter (`core/KalmanFilter.kt`).
- **Two rings per store.** You count as arrived after 120 s inside the inner
  ring (the store's radius, 50 m by default). You count as having left after
  180 s outside the outer ring (twice the radius). The gap between the rings
  stops GPS jitter at the door from flapping between states.
- Arrival opens the in-store screen. "I'm here" on any store does the same by
  hand.

## Learning the aisle order (`engine/LayoutLearning.kt`)

While you're in a store, each check-off is logged with a timestamp. When you
leave:

1. Each ordered pair of categories checked off in that visit adds evidence for
   "A comes before B", weighted by `exp(-Δt / 300 s)`. Things checked off close
   together say more about the layout than things 20 minutes apart (pairs more
   than 30 minutes apart are ignored).
2. Evidence in both directions nets out. The stronger direction is kept if its
   margin is above 0.1.
3. Cycles are broken by repeatedly removing the weakest edge in a cycle, a
   greedy feedback-arc-set.
4. Kahn's topological sort gives the walk order. Ties go to your list order.

Next time you're in that store, the in-store screen sorts your list in that order.
It also learns store preferences: checking an item off in a store bumps the count
for that category at that store.

## Map (`ui/map/ErrandMap.kt`)

The map uses the MapLibre Android SDK with OpenFreeMap vector tiles (OpenStreetMap
data, no API key), in light and dark styles to match the theme. It draws:

- your stores with their arrival and exit rings;
- the planned route with numbered stops;
- home, and your position.

The same component is the location picker in the store editor and the
"Set home" screen.

## Security

- **Token at rest.** The Home Assistant token is encrypted with AES-256-GCM using
  a key generated in the Android Keystore that can't be exported
  (`data/SecretStore.kt`). The database only ever holds the ciphertext
  (`ks1:…`). Backups don't include the token.
- **Cleartext only on your network.** Home Assistant is usually reached over
  plain `http://homeassistant.local:8123` or `http://192.168.x.x:8123`. Android's
  network security config can't express "private IP ranges", so the platform
  allows cleartext and `core/UrlPolicy.kt` enforces the actual rule:
  - `http`/`ws` are allowed only for `localhost`, `*.local`, `*.lan`,
    `*.home.arpa`, `*.internal`, single-label names, and private, link-local,
    CGNAT/Tailscale or IPv6 ULA addresses;
  - anything else must use `https`/`wss`.

  The check runs when the URL is saved and again before connecting, so the
  token is never sent unencrypted over the internet. The same rule applies to
  the routing server. Tests: `UrlPolicyTest`.

## UI

Single activity, Navigation Compose, Material 3 with dynamic colour
(wallpaper-based on Android 12+), optional pure-black dark theme, and the Outfit
typeface. Screens are in `ui/screens/`:

| Screen | What it does |
|---|---|
| Errands | The list: drag to reorder, swipe to delete with undo, pin, filters. |
| Map | Your stores, rings and the planned route on a map. |
| Stores, store editor | Add and edit stores, with a map picker for the location. |
| Route | The planned trip: stops, arrival times, waits, and directions handed to your maps app. |
| In-store | Your list sorted in the learned aisle order. |
| Settings | Theme, Home Assistant, location and home, routing server, backup/restore, sample data. |

## Build and tests

```
./gradlew testDebugUnitTest   # unit tests (JVM)
./gradlew lintDebug           # Android lint, warnings must stay at zero
./gradlew assembleRelease     # per-ABI + universal APKs
```

Toolchain: AGP 8.13, Gradle 8.14, Kotlin 2.2, compileSdk/targetSdk 36, minSdk 26.
CI (`.github/workflows/android.yml`) runs lint, unit tests and a debug build on
every push and pull request. Release builds are signed with the key named in
`key.properties`, which isn't in the repository.
