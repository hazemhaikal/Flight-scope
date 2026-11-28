# FlightScope

FlightScope is an Android app for replaying and analysing flight tracks in 3D. It opens Tacview-style ACMI recordings and GPS tracks (GPX, KML, CSV), plays them back on a 3D scene with textured aircraft models, and gives you charts, measurements, a map view and exports.

It is a work in progress. It does not replace Tacview (see [Limits](#limits)).

## Features

**Recordings and formats**
- ACMI import: plain `.acmi`, `.txt.acmi` and `.zip` archives (ACMI 2.x parser with streaming extraction).
- GPX import, plus KML and CSV tracks (converted to GPX internally; nothing is invented, missing time or elevation stays missing).
- Open from the Android share sheet or "Open with": FlightScope appears as a target for GPX, KML, CSV and ACMI files.
- Export a library recording as CSV or GPX.
- GPX tracks can be linked to an ACMI recording for comparison.

**3D playback**
- OpenGL ES viewport with orbit, free, follow, chase, top-down and profile camera presets, orbit and pan gestures, playback speed control.
- Textured 3D aircraft: F-16, F-22, Su-27, Mirage 2000, Rafale, C-130, AH-64, CH-47, Ka-52, Mi-24, with spinning rotors and propellers. Other types use generic procedural shapes (twin-jet, stealth, delta, airliner, helicopter, CASA C-295).
- Time-of-day lighting from the recording time and position (auto or fixed day), star field at night.
- Trail colouring by track, speed or altitude. Radar rings and cone overlay.
- In flight the aircraft is drawn exactly on its track point.
- Screen recording of the viewport with the data overlay (REC button).

**Altitude: MSL and AGL**
- GPX `<ele>` values are treated as altitude above mean sea level, exactly as logged. No geoid/ellipsoid correction is applied.
- AGL is MSL minus ground elevation under the aircraft. Ground elevation comes from Terrarium elevation tiles (see [Data sources](#data-sources-and-credits)), loaded when you open a track and cached on disk. The first load needs internet.
- Labels and the HUD show both MSL and AGL when terrain data is available, and a not-available marker when it is not.
- ACMI radar altitude takes priority when present. Ground calibration modes (GND AUTO, ON GND, RAW ALT FLAT GND) control how ground level is chosen for GPX tracks.

**Analysis**
- Flight statistics, charts with selectable channels (altitude MSL, radar altitude AGL, ground speed, TAS, IAS, Mach, heading, ground track, pitch, roll, vertical speed, turn load factor estimate, fuel) against time or distance, and custom chart cards.
- Vertical flight profile (recorded altitude against distance).
- Measurement tool between points or aircraft, and a flight comparison section.
- Attitude estimate for GPX tracks that carry no attitude data (labelled as an estimate).
- Units toggle (metric or aviation) and coordinate formats (DMS and UTM).

**Map**
- Map view with Standard (OpenStreetMap), Satellite (USGS imagery), Topographical (OpenTopoMap) and Elevation (USGS shaded relief) layers.
- Bounded offline tile caching for layers whose licence allows it. Bulk download is disabled for OpenTopoMap; the standard OSM layer is live viewing only.

## Build and install

The repository does not include the Gradle wrapper. Open it in Android Studio (which syncs Gradle for you) or install Gradle yourself. Requirements: Android Studio (recent stable) or the Android SDK with JDK 17+, internet access for Gradle.

```
gradle :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Install it with `adb install`. The app needs Android 7.0 (API 24) or newer and is built against API 36.

Run the unit tests with:

```
gradle :app:testDebugUnitTest
```

At the time of the last full run on the maintainer's build machine: 41 test classes, 164 tests, 0 failures. The tests run on the JVM (JUnit, Robolectric). They do not run the OpenGL renderer on a device.

## Data sources and credits

3D aircraft models are third-party work, licensed CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). They were modified for FlightScope: converted, rescaled, unneeded parts removed, rotors and propellers separated, textures repacked and downscaled. The C-130 and Mi-24 were additionally re-textured with an Egyptian Air Force livery projected from user-provided reference images; their geometry is unchanged.

| Aircraft | Model | Author | Source |
|---|---|---|---|
| Mi-24 | Mi-24 Hind | Duane's Mind | https://sketchfab.com/3d-models/mi-24-hind-004d68143e1a4df88e136dbc0a05f181 |
| AH-64 | AH-64D Apache Longbow | ttfh3500 | https://sketchfab.com/3d-models/ah-64d-apache-longbow-957b170a1c934a2ea9c03fae7df57946 |
| C-130 | PSX C-130 CARGO PLANE | EZ-GAZI | https://sketchfab.com/3d-models/psx-c-130-cargo-plane-6b0ec4f01d714e42b35e2a155d0906ed |
| CH-47 | Helicopter Low Poly - Chinook CH-47 | Machine Meza (maurib98) | https://sketchfab.com/3d-models/helicopter-low-poly-chinook-ch-47-72b5123bda964e9aa5343384734977e2 |
| F-16 | F-16 Fighter Jet | iedalton | https://sketchfab.com/3d-models/f-16-fighter-jet-d84491f443384ee488593cc6f0f0839e |
| F-22 | Lockheed Martin F-22 Raptor | andertan | https://sketchfab.com/3d-models/lockheed-martin-f-22-raptor-7e7b3c372e374dda98e70208d09cfdcf |
| Ka-52 | Lowpoly Ka-52 | SIpriv (S1Priv) | https://sketchfab.com/3d-models/lowpoly-ka-52-1b47fb709d634ea987a3bb1a30c1507b |
| Mirage 2000 | Mirage2000 | manilov.ap | https://sketchfab.com/3d-models/mirage2000-3efefc5b6230418eb5d39a4afcb95657 |
| Rafale | Dassault Rafale | andertan | https://sketchfab.com/3d-models/dassault-rafale-fabb8472bc2e413282c80406b13ff1a7 |
| Su-27 | Sukhoi Su-27 | Rhine_Lab_Muelsyse | https://sketchfab.com/3d-models/sukhoi-su-27-b5580567a2e747a1b7db47cfd8d8ecc7 |

The same list is in `app/src/main/resources/aircraft/CREDITS.txt` and the credit lines are shown in the app. No endorsement by the model authors is implied.

Map and terrain data:
- Map layers: © OpenStreetMap contributors (ODbL); USGS The National Map imagery and 3DEP shaded relief (public domain); © OpenTopoMap (CC-BY-SA) with SRTM contours. Each layer's attribution and policy note is defined in the app.
- Terrain elevation for AGL: Terrarium-encoded tiles from the AWS Open Data "Terrain Tiles" dataset, https://registry.opendata.aws/terrain-tiles/ . See that page for the dataset's own source attributions.

The FlightScope source code does not yet have a licence file. Until the owner adds one, no licence to reuse the code is granted.

## Limits

- FlightScope is a viewer and analyser. Live simulator recording, remote control, an SDK and online debriefing (all parts of Tacview) are not implemented.
- The 3D ground is flat and procedural. Real terrain relief is not drawn; elevation data is used only to compute AGL.
- AGL accuracy depends on the terrain tile resolution. Without internet at first load or without tile coverage, terrain AGL is not available.
- GPX altitude is assumed to be MSL. If a logger writes GPS ellipsoid height, AGL can be off by the local geoid offset (tens of metres in some regions).
- Attitude for GPX tracks is estimated from motion, not measured.
- Several aircraft use generic shapes instead of a specific textured model.
- The Egyptian liveries on the C-130 and Mi-24 are projected from illustrations. They are close but not pixel-exact, and some surfaces are stretched.
- The app has been built and unit-tested, but not validated across a range of devices.
