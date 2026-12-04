# Pulse

Pulse is a private heart-rate monitor. It talks to a Polar chest strap (H10, H9, or any strap that uses the standard Bluetooth Heart Rate Service), shows the live beat, and stores workouts on the phone. There is no account. The database stays on the device. A NAS copy is sent only when you turn that on and only on the Wi-Fi you mark as home.

Age defaults to 18. Max heart rate is `220 − age`, and that age can be changed in Settings.

## Changelog

### 1.4.1

Security pass. NAS uploads run only on the Wi-Fi saved with **Use current Wi-Fi as home** (name, access point, and subnet), and the SMB session requires signing and encryption. Host, share, and folder start empty. Sign-in is encrypted with a keystore AES key. CSV cells are quoted and formula characters are neutralized. Debug launch extras are ignored unless the build is a debug build. The release build is minified and not debuggable, and it is signed with the same key as 1.4.0.

### 1.4.0

Settings adds **Save to NAS (SMB)**. Host, share, and folder are filled in by you. Username, password, and an optional domain are not stored in the log database. With **Upload to the NAS** on, Pulse sends `pulse-YYYY-MM-DD.csv` on its own: after the midnight export, about once an hour on Wi-Fi, and again when Wi-Fi reconnects. The same file name is overwritten. Days that never made it across are sent on the next run. **Test connection** reports success or a short error. **Export now** is still there and is not required. The Room database is not wiped on upgrade.

### 1.3.0

Settings has a **Log file location** section. **Save logs to** is App storage (the default; the CSV stays inside Pulse) or Phone folder, which opens Android’s folder picker and keeps a persistable permission. The chosen folder is shown, for example `Documents › PULSE`, with **Change**. If that permission is lost, Pulse falls back to App storage and says so. **Auto-export daily CSV at midnight** writes `pulse-YYYY-MM-DD.csv` for the previous day into that folder and replaces the file if it runs again. It uses WorkManager, not an exact alarm and not a wake lock. If the phone is off at midnight, the next run writes every missed day. **Export now** writes today’s file, then opens the share sheet so you can pick Proton Drive or another app. Proton Drive does not appear in the folder picker, so it cannot be the automatic destination. The heart-rate database on the phone is unchanged, and nothing is encrypted differently.

### 1.2.0

All-day logging. With **Record all day while connected** on (the default), every reading is stored while the strap is connected, not only during a workout. A low-priority notification (`PULSE is recording · 72 bpm`) keeps the link up with the screen off. Stop ends recording. A brief drop reconnects without writing a second row for the same second. The Log tab lists each local day (time recorded, min, average, max, a resting estimate, and time in zone) and a full-day chart with workout samples marked. Export one day or every day as CSV. **Keep daily logs** can be Forever (the default), 7, 30, or 90 days. Turn the toggle off to match 1.1.1, where only a started workout is recorded in the background.

The foreground service does not hold a wake lock. Between Bluetooth notifications the CPU can sleep. The ongoing cost is the radio and a low-priority notification, not a bright screen. Expect more battery use on days you wear the strap for hours than on workout-only days.

### 1.1.1

Default age is 18. The application id is `com.pixelwebdev.pulse`.

![Live heart rate with the debug simulator](docs/screenshots/live.png)

![Workout history seeded from the simulator](docs/screenshots/history.png)

## Install the debug APK

The debug APK is `app/build/outputs/apk/debug/app-debug.apk` after a local build. The release APK is `app/build/outputs/apk/release/app-release.apk`. Version 1.4.1 is published with this project as `Pulse-1.4.1.apk`. It upgrades 1.4.0 in place because the application id and the signing key are unchanged.

Android will warn that the app is not from the Play Store. That is expected for a personal sideload.

1. Copy `Pulse-1.4.1.apk` onto the phone (USB, or a file you send yourself).
2. On the phone, open the APK from the Files app (or from the notification if you downloaded it).
3. If Android says the install is blocked, open **Settings → Apps → Special app access → Install unknown apps** and allow the app you used to open the file (Files, Chrome, or Drive). Then tap the APK again.
4. On the "App blocked to protect your device" screen, tap **More details** (or the menu) and then **Install anyway**. Play Protect shows this for any APK that did not come from the Play Store.
5. Open **Pulse**.
6. Allow **Nearby devices** and **Location**. Location is requested on every Android version Pulse supports, and Android 13 and later also asks for **Nearby Wi-Fi devices**. Those two permissions are only used when you tap **Use current Wi-Fi as home**, so Pulse can read the Wi-Fi name and access point. Pulse does not read GPS and does not record where the phone is. On Android 11 and earlier, location is also what the system requires for a Bluetooth scan.
7. Allow notifications if asked. That notification is what keeps all-day logging, and workouts, alive with the screen off.

The app targets Android 8.0 and newer (`minSdk 26`).

## Pair the Polar strap

The H10 and H9 speak the standard Heart Rate Profile. Pulse connects to service `0x180D` and subscribes to Heart Rate Measurement `0x2A37`. You do not pair the strap in Android's Bluetooth settings. A system pairing can even get in the way.

1. Moisten the electrode pads and fasten the strap snugly just below the chest, with the logo upright. The sensor wakes when it detects skin. A small blink means it is on.
2. If a watch is already connected, disconnect it. The H10 can keep two BLE links. The H9 can keep one, so it will not advertise while a watch holds it.
3. In Pulse, tap **Scan for strap** and choose the device named like `Polar H10` or `Polar H9` plus its id.
4. Pulse remembers that address and reconnects the next time it opens, as long as **Reconnect automatically** is on in Settings and Bluetooth permission is still granted.
5. Battery percentage appears when the strap exposes the standard Battery Service (`0x180F`). The H10 does. The H9 often does not, so a missing percentage is normal.

If nothing shows up: wet the electrodes again, toggle phone Bluetooth, and make sure the strap is not connected to a watch. On Android 11 and earlier, location services must be switched on for the scan. That is an Android restriction, not a location log.

## A workout

**Start workout** begins a session. Pause and stop are on the live screen and on the notification. The notification is a foreground service, so samples keep arriving with the screen off or the app in the background. Duration excludes paused time. Average heart rate is the mean of the samples. Time in zone closes each interval when the next beat arrives, and ignores gaps longer than 2.5 seconds so a dropped link does not inflate a zone.

Stop the workout and it shows up under History. Open a session for the full chart, zone times, and RR intervals. **Share** writes a CSV and hands it to the Android share sheet. Delete removes that session from the phone.

## Daily log

With **Record all day while connected** on, Pulse writes one row per second (timestamp, bpm, and RR intervals when the strap sends them) for as long as the strap stays connected. Days are local calendar days. The Log tab shows time recorded, min, average, max, a resting estimate (the lowest 60-second average, or the lowest beat if the day is shorter), and time in each zone. Open a day for the full chart. Magenta dots are samples that also belong to a workout. Workouts stay in History as their own sessions.

**Export** on a day, or **Export all**, uses the same CSV style as a workout, with an `in_workout` column. **Keep daily logs** in Settings is Forever unless you pick 7, 30, or 90 days. Older days are removed the next time a sample is stored.

Turn the toggle off and Pulse behaves as in 1.1.1: the foreground service runs only after **Start workout**.

**Log file location** in Settings can also copy each day to a folder on the phone. App storage is the default. Phone folder uses the system folder picker. Midnight auto-export is off until you turn it on. It does not hold a wake lock: WorkManager runs it in a maintenance window around local midnight, and if the phone was off it catches up the next time that job runs. **Export now** writes today and opens the share sheet.

## Zones

Zones are a percentage of max heart rate, using integer division `(bpm × 100) / max`.

| Zone | Percent of max | At age 18 (max 202) |
| --- | --- | --- |
| Rest | 50–60% (slower stays here) | under 122 bpm |
| Fat burn | 60–70% | 122–141 bpm |
| Cardio | 70–85% | 142–171 bpm |
| Peak | 85–100% | 172 bpm and up |

The live BPM number and the ECG sweep use that zone color. The hero heart stays the brand magenta and cyan mark. Kcal is not shown: there is no body weight on the phone, so a calorie estimate would be a guess.

Change age in Settings and the thresholds update. A workout keeps the max heart rate it started with.

RR intervals are recorded when the strap sets the RR flag in the measurement packet. They are stored in milliseconds (the spec sends them in units of 1/1024 second).

## Debug simulator

Settings → **Debug** is visible on debug builds.

- **Simulate heart rate** streams a kettlebell-style curve, RR intervals, and a 76% battery, with no strap. A **SIM** chip stays on the live screen so a fake session is obvious.
- **Add demo workouts** inserts two finished sessions (kettlebell complexes, weighted vest walk) if they are not already there.

Turn the simulator off before a real session, or the recording will be the fake curve.

## Build from source

You need JDK 17 or newer and the Android SDK (compile SDK 35, build-tools 35).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"   # or your SDK path
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## Sign a release

A release APK is signed only when `keystore.properties` exists in the project root. That file is gitignored, and so are `*.keystore`, `*.jks`, and `*.p12`. Nothing in git contains the key or its password.

```properties
keyAlias=
```


```bash
./gradlew :app:assembleRelease
```

The signed file is `app/build/outputs/apk/release/app-release.apk`. If `keystore.properties` is missing, the release build is unsigned.

Unit tests cover 8-bit and 16-bit Heart Rate Measurement packets, RR intervals, energy-expended offset, sensor contact, zone boundaries (including the default age of 18), time-in-zone accounting, daily grouping across midnight, the one-row-per-second throttle, resting and zone stats, log retention, daily CSV file names, midnight catch-up, and overwrite of the same day’s file. They do not need a device.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Headless emulator framebuffers often come back black. The screenshots above were taken from the running app by launching it with a `capture` extra, which draws the window into a PNG under the app's external files directory:

```bash
adb shell am start -n com.pixelwebdev.pulse/.MainActivity --ez simulate true --es screen live --es capture live
adb shell am start -n com.pixelwebdev.pulse/.MainActivity --ez seed true --es screen history --es capture history
```

## Designer assets

The PULSE kit is applied. The style guide and source files are in `design/pulse/`. Runtime copies:

- Palette and type: `app/src/main/java/com/pixelwebdev/pulse/ui/theme/PulseTheme.kt`
- Live heart: `heart_body.png` and `heart_glow.png`, tinted to the zone. The brand `hero_heart.png` is not the live heart.
- Reference loop: `app/src/main/res/raw/heartbeat.mp4` is a fixed 60 BPM clip and is not played. Each beat is scheduled from the strap's RR intervals (or `60 / BPM` when a packet has none), with a lub at 70 ms and a smaller dub at 230 ms. The ECG is a 3 second scrolling trace of `ecg_line.svg`.
- Motion spec: `design/pulse/live-pulse-spec.md`.
- Adaptive icon: `ic_launcher_foreground.png` over `ic_launcher_background.png`
- Notification icon (white silhouette): `app/src/main/res/drawable/ic_stat_heart.xml`
- Type: Orbitron 500/700, Rajdhani 500/600/700, and Inter 400/500/600 under `res/font`. Licenses are in `third_party/`.

## Privacy

`android:allowBackup` is false, so Android will not upload the workout database to cloud backup. Sessions and the daily log live in a Room database named `pulse.db` in the app's private storage. Pulse declares the internet permission only so it can reach an SMB share on the local network when **Upload to the NAS** is on. That copy uses the same daily file names. NAS sign-in is kept in encrypted preferences and is not written into the database, the CSV, or the log.

Pulse is a training log, not a medical device.
