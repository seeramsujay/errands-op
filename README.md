<p align="center">
  <img src="assets/logo.svg" alt="" width="96" height="96" />
</p>

<h1 align="center">Errands</h1>

<p align="center">
  A shopping list for Android that plans the trip: which stores, in what order, and where things are once you're inside.
</p>

<p align="center">
  <a href="https://github.com/seeramsujay/errands-op/actions/workflows/android.yml"><img src="https://github.com/seeramsujay/errands-op/actions/workflows/android.yml/badge.svg" alt="CI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="MIT licence" /></a>
  <a href="https://github.com/seeramsujay/errands-op/releases/latest"><img src="https://img.shields.io/github/v/release/seeramsujay/errands-op" alt="Latest release" /></a>
</p>

<p align="center">
  <img src="docs/screenshots/errands.webp" width="200" alt="The errands list with route stop badges" />
  <img src="docs/screenshots/route.webp" width="200" alt="A planned route with arrival times" />
  <img src="docs/screenshots/map.webp" width="200" alt="Map with stores and the route" />
  <img src="docs/screenshots/map-dark.webp" width="200" alt="The map in dark mode" />
</p>

## What it does

- **One list, synced with Home Assistant if you want.** It uses any Home Assistant
  to-do list (`todo.shopping_list` by default), both ways. It works fully offline;
  edits catch up when the connection is back.
- **"I'm going out" plans the trip.** It picks which of your stores to visit and in
  what order. It works around opening hours, prefers the stores you usually buy
  each thing at, and leaves cold and frozen items for last.
- **A real map.** Your stores, their arrival areas, home, you, and the planned
  route, on OpenStreetMap.
- **Knows when you've arrived.** With live GPS on, staying near a store for a couple
  of minutes switches to the in-store view.
- **Learns each store's layout.** The order you tick things off becomes that
  store's aisle order, so your list is sorted the way you walk next time.
- **You stay in charge.** Route suggestions show as small "Stop 2" badges; your own
  order, pins and items are never changed for you.

Material 3 with wallpaper colours, light/dark/pure-black themes, no account, no
analytics, and no Google Play Services needed.

## Install

Download the APK for your phone from the
[latest release](https://github.com/seeramsujay/errands-op/releases/latest):

- `arm64-v8a` for almost any phone from the last several years;
- `armeabi-v7a` for older 32-bit phones;
- `universal` if unsure (bigger).

Android 8.0 or newer.

> **Coming from an older version?** Version 2.1 has a new app id
> (`io.github.seeramsujay.errands`), so it installs next to 1.x (Flutter,
> `com.oplist.op_list`) and 2.0.0 (`com.oplist.errands`) instead of replacing
> them, and doesn't see their data. If your list lives in Home Assistant, just
> connect again and it syncs back. Stores and learned layouts from those versions
> can't be carried over. From 2.1 on, Settings → Your data → Back up saves
> everything to a file you can restore on any install.

## Getting started

1. **Add your stores** (Stores → Add store): tap the map where each store is, then
   set its opening hours and what it sells. Or tap **Try sample data** to explore
   with a few demo stores in Bangalore.
2. **Set home** (Settings → Location → Home), or switch on **Live GPS**.
3. Add errands, then tap **I'm going out**.
4. Optional: connect **Home Assistant** in Settings with your server address and a
   long-lived access token (Home Assistant → Profile → Security).

### About Home Assistant over http

Plain `http://` is only allowed to addresses on your own network, such as:

- `homeassistant.local`, `*.lan`, `*.home.arpa`;
- private IPs like `192.168.x.x` and `10.x.x.x`;
- Tailscale `100.64.0.0/10` addresses.

Anything reachable over the internet must use `https://`, so your token is never
sent unencrypted. The token is stored encrypted with a key kept in the phone's
Android Keystore.

## How it works

The route planner looks at every combination of stores and orders for up to 12
groups of items, and uses a fast heuristic beyond that. It accounts for:

- travel time;
- waiting for a store to open;
- how long cold items are carried;
- how much you like each store.

Travel times are estimated from straight-line distance unless you point it at an
[OSRM](https://project-osrm.org/) server (Settings → Routing → Road travel times).

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the details: data model, sync,
the solver, geofencing and layout learning. [docs/ROADMAP.md](docs/ROADMAP.md) lists
what might come next.

## Building

Needs JDK 17 or newer and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest      # unit tests
./gradlew lintDebug              # lint
./gradlew installDebug           # build and install on a connected device
```

Debug builds install as "Errands (debug)" next to the release app. To sign
release builds, put a `key.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) in the project root. It's git-ignored. Without one, release builds
fall back to the debug key.

## Credits

- Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright),
  tiles by [OpenFreeMap](https://openfreemap.org), rendered with
  [MapLibre](https://maplibre.org).
- [Outfit](https://github.com/Outfitio/Outfit-Fonts) typeface, SIL Open Font
  License 1.1.
- Drag-to-reorder by [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable).

## License

[MIT](LICENSE)
