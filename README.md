# GlenKart

**Native Android arcade kart racer** (not a browser game). Scottish Glencraft vibes. Offline. Tiny APK.

- Package: `com.glencraft.glenkart`
- App label: **GlenKart**
- Version: **0.1**
- Min Android: 5.0 (API 21) · Target API 34 · Landscape

## Install

1. Download [`GlenKart-v0.1.apk`](./GlenKart-v0.1.apk) on your Android phone.
2. Open the file and allow install from this source if asked.
3. Tap **GlenKart** — plays fully offline, no internet needed.

## What's in v0.1

- 3 tracks: **Dalmuir Circuit**, **Loch Lomond Loop**, **Clydebank Shipyard**
- 4 racers: **Frankie**, **Highland Lad**, **Loch Nessie**, **Clyde Bot**
- Mode-7 perspective track, drift mini-turbo (blue → orange sparks), boost pads
- Mystery boxes: Turbo Surge, Thistle Trap, Curling Stone, Tartan Shield, Storm Bolt
- 5 AI rivals · 3-lap races · minimap · HUD
- Touch controls (Auto-Gas on) · Bluetooth / TV gamepad · synth sound + mute

100% original. No Nintendo content.

## Build from source

Needs Android SDK build-tools 34 + platform android-34 (or edit paths in `build.sh`).

```bash
./build.sh
# outputs GlenKart-v0.1.apk (signed debug)
```

## Project layout

```
app/
  AndroidManifest.xml
  src/com/glencraft/glenkart/   # MainActivity, GameView, AudioEngine
  res/                         # icons + strings + theme
build.sh
GlenKart-v0.1.apk
```
