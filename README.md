# PULSE

PULSE is an Android heart-rate monitor for a Polar chest strap. It talks to the strap over Bluetooth Low Energy using the standard Heart Rate Service, shows a live beat, and keeps workouts on the phone. There is no account and no cloud. All data stays on the device.

![Live heart rate](docs/screenshots/live.png)

![Workout history](docs/screenshots/history.png)

<p align="center">
  <img src="design/pulse/icon-512.png" width="128" alt="PULSE app icon">
  &nbsp;&nbsp;
  <img src="design/pulse/hero-heart.png" width="160" alt="PULSE hero heart">
</p>

![Design sheet](design/pulse/preview.png)

Built with Kotlin and Jetpack Compose (`minSdk` 26, Android 8.0 and newer). Version **1.1.0**.

## Install

Sideload the APK from this repository’s [Releases](https://github.com/pixel-webdev/pulse/releases) page (start with **v1.1.0**). Android will warn that the app is not from the Play Store. That is expected for a personal sideload.

1. On your phone, download `Pulse-1.1.0.apk` from the release.
2. Open the file in the Files app (or from the download notification).
3. If Android blocks the install, go to **Settings → Apps → Special app access → Install unknown apps** and allow the app you used to open the file (Files, Chrome, or Drive). Then open the APK again.
4. If Play Protect shows “App blocked to protect your device,” tap **More details** and **Install anyway**.
5. Open **PULSE**.
6. Allow **Nearby devices** (Android 12 and later) or **Location** (Android 11 and earlier). Location is only required so older Android versions can scan for Bluetooth devices. PULSE does not read GPS.
7. Allow notifications if asked. The workout notification is what keeps recording going with the screen off.

The v1.1.0 APK is a **debug** build, signed with the Android debug certificate, so the Play Protect warning is expected.

## Pair the Polar strap

PULSE uses the standard Heart Rate Profile: service `0x180D` and Heart Rate Measurement `0x2A37`. You do not pair the strap in Android’s Bluetooth settings. A system pairing can get in the way.

1. Moisten the electrode pads and fasten the strap snugly just below the chest, with the logo upright. The sensor wakes when it detects skin.
2. If a watch is already connected, disconnect it. An H10 can keep two BLE links; an H9 can keep one, so it will not advertise while a watch holds it.
3. In PULSE, tap **Scan for strap** and choose the Polar device.
4. PULSE remembers that address and reconnects the next time it opens, as long as **Reconnect automatically** is on in Settings and Bluetooth permission is still granted.
5. Strap battery appears when the device exposes the standard Battery Service (`0x180F`). Some straps do not, so a missing percentage is normal.

If nothing shows up: wet the electrodes again, toggle phone Bluetooth, and make sure the strap is not connected to a watch. On Android 11 and earlier, location services must be switched on for the scan. That is an Android restriction, not a location log.

## Features

- A live screen with a large BPM number, a heart that pulses on each real beat (from RR intervals, or `60 / BPM` when a packet has none), zone colors that fade smoothly, and a scrolling ECG line.
- Workout recording in a foreground service, so samples keep arriving with the screen off or the app in the background.
- History stored locally in a Room database, with a detail view, zone times, and CSV export through the Android share sheet.
- Strap battery when the hardware reports it.
- A debug heart-rate simulator and a **Reduce motion** setting.
- Max heart rate is editable in Settings (zones are percentages of that maximum). The default age is 18, so the default max is 202 (`220 − 18`).

## Zones

Zones use a percentage of max heart rate. The live BPM number, zone chip, and ECG line take the active zone color. The hero heart stays the brand magenta-and-cyan mark.

| Zone | Percent of max | Color |
| --- | --- | --- |
| Rest | 50–60% | `#3D9BFF` |
| Fat burn | 60–70% | `#2EE6A6` |
| Cardio | 70–85% | `#FFB020` |
| Peak | 85–100% | `#FF2D6A` |

Palette: magenta `#FF2D6A`, cyan `#00E8FF`, background `#05070C`. Fonts are Orbitron, Rajdhani, and Inter (bundled; SIL Open Font License text is in `third_party/`).

## Debug simulator

On debug builds, Settings includes a **Debug** section.

- **Simulate heart rate** streams a workout-style curve with no strap. A **SIM** chip stays on the live screen so a fake session is obvious.
- **Add demo workouts** inserts two finished sessions if they are not already there.

Turn the simulator off before a real session, or the recording will be the fake curve.

## Build from source

You need JDK 17 or newer and the Android SDK (compile SDK 35).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"   # or your SDK path
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

There are 46 unit tests for heart-rate packet parsing (including RR intervals), zone math, beat scheduling, and session accounting. They do not need a device or a strap.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Designer source and the motion spec live in `design/pulse/`.

## Privacy

PULSE does not declare the internet permission. `android:allowBackup` is false, so Android will not upload the workout database to cloud backup. Sessions live in a Room database in the app’s private storage.

PULSE is a training log, not a medical device.

## License

This repository does not include a license.
