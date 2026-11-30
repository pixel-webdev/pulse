# PULSE — Live heartbeat sync

Spec for driving the PULSE heart off a Polar chest strap (H10 or any GATT Heart Rate device) so the lub-dub pulse, the glow, and the ECG sweep follow the real heartbeat.

The visual system, palette, type, and zone hex codes live in `style-guide.md`. This document is the motion and BLE contract. The marketing loop (`heartbeat.mp4`, `heartbeat.gif`, `frames/`) is a fixed 60 BPM showcase — **do not play it as the live heart**. Animate the layered assets in this kit instead.

Likely stack: Kotlin and Jetpack Compose. Algorithms below are framework-neutral. Kotlin sketches are examples, not a required architecture.

Defaults: **age 18**, **max HR = 220 − 18 = 202**, user-overridable.

---

## 1. BLE: Heart Rate Service

Use the standard Bluetooth SIG Heart Rate Profile. You do not need the Polar SDK for live BPM and RR intervals. (Polar’s proprietary PMD ECG stream is out of scope; synthesize the on-screen PQRST from RR / beat times.)

| Item | UUID | Notes |
|---|---|---|
| Heart Rate Service | `0x180D` (`0000180d-0000-1000-8000-00805f9b34fb`) | Primary service |
| Heart Rate Measurement | `0x2A37` | Notify. This is the only characteristic required for the pulse. |
| Body Sensor Location | `0x2A38` | Optional, read once |
| Heart Rate Control Point | `0x2A39` | Optional; reset Energy Expended |
| CCCD | `0x2902` | Write `0x01 0x00` to enable notifications on `0x2A37` |
| Battery Service | `0x180F` | Optional, for a battery pill |

Scan for devices advertising `0x180D`, or for a Polar H10 by name. Connect, discover services, enable notifications on `0x2A37`. Request a high connection priority after connect so notifications stay close to the sensor’s 1 Hz cadence.

The H10 (and most straps) does **not** notify once per beat. It typically notifies about **once per second**, and each packet carries the current BPM plus **one or more RR intervals** accumulated since the last packet. Polar H10 does send RR intervals. If you pulse once per notification, the heart will beat at ~60 pulses/min regardless of the user’s HR. Always schedule from RR (or from `60/BPM` when RR is missing).

### 1.1 Permissions and lifecycle (Android)

- API 31+: `BLUETOOTH_SCAN` (with `neverForLocation` if you can), `BLUETOOTH_CONNECT`.
- API 30 and below: `BLUETOOTH`, `BLUETOOTH_ADMIN`, and usually `ACCESS_FINE_LOCATION` for scans.
- Hold the GATT connection only while the live screen is in use, or in a foreground service if a workout can run in the background. Close the client on teardown. Re-enable notifications after `onServicesDiscovered`, and again after a reconnect.

### 1.2 Heart Rate Measurement (`0x2A37`) layout

Little-endian. Parse with unsigned bytes (`byte.toInt() and 0xFF`).

```
+--------+----------------------+------------------+----------------------+
| flags  | heart rate           | energy expended  | RR-Interval*         |
| 1 byte | uint8 or uint16      | uint16, optional | uint16, 0..N, opt.   |
+--------+----------------------+------------------+----------------------+
```

**Flags (byte 0):**

| Bits | Field | Meaning |
|---|---|---|
| 0 | HR format | `0` = BPM is `uint8` (1 byte). `1` = BPM is `uint16` (2 bytes, little-endian). |
| 1–2 | Sensor contact | `0` or `1`: contact feature not supported. `2`: feature supported, **no contact**. `3`: feature supported, **contact detected**. |
| 3 | Energy Expended | `1` = a `uint16` energy field in kilojoules follows the BPM. |
| 4 | RR-Interval | `1` = one or more RR values follow (after energy, if present). |
| 5–7 | Reserved | Ignore. |

**Heart rate.** Unsigned BPM. uint16 is rare on a chest strap (HR is almost always < 255) but you must honor the flag.

**Energy expended.** Skip two bytes when the flag is set. Not used for the pulse.

**RR intervals.** Each value is a `uint16` in units of **1/1024 seconds**.

```
rr_seconds = raw / 1024.0
rr_millis  = raw * 1000.0 / 1024.0
```

A packet may contain several RR values, in the order they occurred. Consume all of them. Do not infer RR from notification timestamps — that duplicates Polar’s own RR when both are present, and is a worse estimate when they are not.

**Sanity window.** Drop an individual RR if it is outside `300–2000 ms` (30–200 BPM). Keep the packet’s BPM anyway. If every RR in a packet is dropped, fall back to `60/BPM` for that second.

**Contact bit.** If bits 1–2 equal `2` (feature supported, no contact), treat the sample as unusable and move toward the **signal lost** state. Polar H10 may leave this feature unset (`0`/`1`); in that case, detect loss by a notification gap instead (see §2.3).

### 1.3 Parse sketch

```kotlin
data class HrSample(
    val bpm: Int,
    val rrSeconds: List<Double>,
    val contact: Contact,          // UNKNOWN, OFF, ON
    val timestampNanos: Long,
)

fun parseHeartRateMeasurement(bytes: ByteArray, tNanos: Long = System.nanoTime()): HrSample {
    var i = 0
    val flags = bytes[i++].toInt() and 0xFF
    val hr16 = flags and 0x01 != 0
    val contactBits = (flags shr 1) and 0x03
    val hasEnergy = flags and 0x08 != 0
    val hasRr = flags and 0x10 != 0

    val bpm = if (hr16) {
        val v = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
        i += 2
        v
    } else {
        bytes[i++].toInt() and 0xFF
    }

    if (hasEnergy) i += 2

    val rrs = buildList {
        if (hasRr) {
            while (i + 1 < bytes.size) {
                val raw = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
                i += 2
                val seconds = raw / 1024.0
                if (seconds in 0.300..2.000) add(seconds)
            }
        }
    }

    val contact = when (contactBits) {
        2 -> Contact.OFF
        3 -> Contact.ON
        else -> Contact.UNKNOWN
    }
    return HrSample(bpm, rrs, contact, tNanos)
}
```

Worked example, a typical H10-style packet at a hard effort:

```
10        flags: RR present, uint8 BPM, no energy, contact feature not signalled
94        BPM = 148
8A 01     RR = 0x018A = 394 / 1024 = 0.385 s
91 01     RR = 0x0191 = 401 / 1024 = 0.391 s
```

Two beats are queued from this one notification. The 148 BPM field is what you show in Orbitron; the RR list is what you schedule the pulse from.

---

## 2. Beat scheduling

Goal: fire one lub-dub **per real beat**, at close to the instant the next beat is due, even though packets arrive late and in batches.

### 2.1 Sources, in order

1. **RR queue** — preferred. Enqueue every valid RR from `0x2A37`, in order.
2. **`60 / BPM`** — fallback when a packet has a BPM but no usable RR (some straps, or a dropped-RR packet).
3. **Last good interval** — short gaps only, see §2.3.

Smooth the displayed BPM with a light EWMA if the number flickers (α ≈ 0.35 per packet). Do **not** EWMA the RR used for scheduling; that would smear the beat.

### 2.2 Jitter buffer and predicted next beat

RR values describe beats that already happened, usually within the last second. A small buffer absorbs batch arrivals so the animation does not fire two or three lub-dubs the instant a packet lands.

Recommended parameters:

| Parameter | Value | Role |
|---|---|---|
| Target buffer | 1 beat, or ~350–450 ms, whichever is shorter | Delay before the first scheduled beat of a batch |
| Max backlog | 1.5 s of unplayed RR | Anything older is dropped (see gaps) |
| Min spacing | 300 ms (200 BPM) | Clamp so the animation can still finish a lub-dub |
| Max spacing | 2000 ms (30 BPM) | Longer than this is a pause, not a beat |
| Predictor | EWMA of the last 3–5 RRs, else `60/BPM` | Used only when the queue is empty |

Algorithm (run on a monotonic clock, not `System.currentTimeMillis()`):

```
onSample(sample):
    lastBpm = sample.bpm
    lastPacketAt = now
    for rr in sample.rrSeconds: queue.push(rr)
    if queue is empty and sample.bpm > 0:
        queue.push(60.0 / sample.bpm)          # one fallback interval
    if nextBeatAt is unset:
        nextBeatAt = now + min(targetBuffer, predictedRr)

onFrame(now):                                  # or a scheduled delayed job
    if nextBeatAt is unset: return
    if now < nextBeatAt: return
    fireLubDub(period = currentPeriod)         # start the keyframe clip
    if queue is not empty:
        currentPeriod = clamp(queue.pop())
    else:
        currentPeriod = clamp(predictedRr)     # 60/BPM or RR EWMA
    nextBeatAt = nextBeatAt + currentPeriod
    # Catch-up: if we are still behind after popping, drop stale intervals
    while queue is not empty and nextBeatAt < now - 0.250:
        currentPeriod = clamp(queue.pop())
        nextBeatAt = now                       # resync rather than rapid-fire
    predictedRr = ewma(predictedRr, currentPeriod)
```

`fireLubDub` starts the scale/glow clip in §3, with `period = currentPeriod`. If a new beat starts while the previous dub is still decaying (only happens near the 200 BPM clamp), **replace** the previous clip; do not add the two envelopes.

A predicted next-beat time (`nextBeatAt + predictedRr` when the queue is empty) keeps the heart ticking through a single missed packet. As soon as real RRs arrive, pop those instead of the prediction so you do not drift.

### 2.3 Missed packets, duplicates, and gaps

- **Duplicates.** Use only the RR fields from `0x2A37`. Do not also schedule a beat on the notification itself. If you ever see an identical RR list on two packets with the same BPM in the same 200 ms window, keep the first.
- **Missed packet (soft).** No notification for **2.5 s**: keep animating from the predictor / last BPM, dim nothing yet, but mark the signal as stale in the UI if you want.
- **Signal lost (hard).** No notification for **5 s**, or sensor contact = OFF, or `onConnectionStateChange` ≠ connected. Enter the **signal lost** state (§5). Flush the RR queue. Do not invent beats after this point.
- **Burst after a gap.** When a packet arrives with a pile of RRs that span the gap, **drop RRs older than 1.5 s** and resync `nextBeatAt = now + targetBuffer`. Playing the whole backlog will stutter the heart.
- **Out-of-range BPM** (0, or > 220) : ignore the sample, do not reset the scheduler.
- **Reconnect.** After GATT comes back and the first valid sample arrives, treat it like a fresh start (`nextBeatAt` unset, empty queue).

---

## 3. Animation curve per beat

The marketing loop in `build_kit.py` uses two Gaussian bumps in **absolute seconds** (at a 1.00 s beat):

| Peak | Time | Scale σ | Scale amp | Glow σ | Glow amp |
|---|---|---|---|---|---|
| Lub | 70 ms | 42 ms | +0.090 (to 1.090) | 55 ms | 1.00 |
| Dub | 230 ms | 34 ms | +0.048 (to 1.048) | 45 ms | 0.55 |

Resting scale is `1.0`. Glow is an opacity multiplier on `heart-glow.png`, 0 at rest (or a very low floor of ~0.15 so the rim does not go dead). Do not exceed these amplitudes — see “Safe motion” in the style guide.

Let `tau` be seconds since the beat fired, and `period` the RR used for that beat.

**Clamp at the extremes:**

- If `period >= 0.40 s` (HR ≤ 150): use the absolute 70 / 230 ms timings. Do **not** stretch lub-dub at low HR; the extra time is diastole, and the heart should sit still between beats.
- If `period < 0.40 s`: scale the whole systolic pair by `k = period / 0.40` so both peaks fit inside the beat. At the 0.30 s clamp (~200 BPM), `k = 0.75`, lub at 53 ms, dub at 173 ms.
- If a live RR is shorter than 0.30 s, still *schedule* at the real RR if you want counting to stay honest, but **run the clip at 0.30 s** so the motion stays readable.

```
k = 1 if period >= 0.40 else max(period, 0.30) / 0.40

scale(tau) = 1
           + 0.090 * gauss(tau, 0.07 * k, 0.042 * k)
           + 0.048 * gauss(tau, 0.23 * k, 0.034 * k)

glow(tau)  = 1.00 * gauss(tau, 0.07 * k, 0.055 * k)
           + 0.55 * gauss(tau, 0.23 * k, 0.045 * k)

gauss(t, mu, sig) = exp(-0.5 * ((t - mu) / sig)^2)
```

### 3.1 Keyframes as a fraction of the beat

Fractions below are `tau / period`, **after** the compression `k` has been applied. They are for a 60 BPM beat (`period = 1.00`, `k = 1`). At other rates, convert back with `t = fraction * period` only when `period >= 0.40`; otherwise use the compressed absolute times above.

| Keyframe | Fraction of a 1.00 s beat | Scale | Glow | Notes |
|---|---|---|---|---|
| Beat start / diastole | 0.00 | 1.000 | 0.00 | |
| Lub rising | 0.03 | ~1.04 | ~0.55 | |
| **Lub peak** | **0.07** | **1.090** | **1.00** | Strongest kick |
| Lub settle | 0.14 | ~1.01 | ~0.25 | |
| **Dub peak** | **0.23** | **1.048** | **0.55** | Smaller second hit |
| Dub settle | 0.32 | 1.000 | ~0.05 | |
| Rest of beat | 0.32–1.00 | 1.000 | 0.00 | Hold; do not ease toward the next beat |

Implement as two Gaussian envelopes, a cubic keyframe sampler, or a Compose `keyframes` spec with those control points and a `FastOutSlowIn` / Gaussian-ish interpolator between them. The Gaussian form is the source of truth.

### 3.2 How the layers map

Composite, back to front, on `#05070C`:

| Layer | File | Per-beat motion | Color |
|---|---|---|---|
| Glow | `heart-glow.png` | Same scale as the body, around the shared centre. Opacity = `0.15 + 0.85 * glow(tau)` (or 0–1 if you prefer it to go fully dark in diastole). | Tint to the **displayed** zone color (§4). |
| Heart body | `heart-body.png` | `scale(tau)` on X and Y, transform origin at the image centre. Use a graphics-layer / `RenderEffect` scale, not a layout resize. | Multiply / tint with the displayed zone color. The file is a white rim and circuits on a dark fill, registered 1:1 with the glow and with `hero-heart.png`. |
| ECG strip | `ecg-line.svg` | **Not** scaled with the heart. A rolling scope under the zone chip. | Same displayed zone color (`currentColor` or a stroke tint). |
| BPM numeral + zone chip | Type, not a bitmap | No scale pulse (it reads as a wobble). Color only. | Same displayed zone color. |

`heart-body.png` and `heart-glow.png` are 2048×2048, transparent, same viewBox as the hero. Decode them at ~2× the display size (512–1024 px is plenty on a phone). Do not use `hero-heart.png` for the live heart: it is already brand magenta/cyan, includes the HUD ring, and will not tint cleanly.

### 3.3 ECG sweep, tied to BPM

There is no live ECG sample stream on `0x180D`. Draw a **synthetic PQRST** at each scheduled beat, using the unit path in `ecg-line.svg`:

- ViewBox `0 0 1000 400`. `x = 0..1000` is one beat, baseline `y = 280`, R peak is up.
- For a beat that starts at `t_i` with period `P_i`, a sample at time `t` maps to `u = (t - t_i) / P_i`, then `x = 1000 * u`.

**Recommended live mode — scrolling paper, 3.0 s window.** The right edge is “now.” Older trace exits left. As HR rises, more complexes pack into the same window, which reads as a faster heart. This is the mode used in `live-pulse-demo.mp4`.

**Alternate mode — brand-style scope wipe.** A bright head travels left to right and wraps. Set the wipe period to `3 * current RR` so exactly three beats are on screen (this matches the 3 s / 3 beat marketing loop at 60 BPM, and the sweep *speed* visibly follows BPM).

In both modes the residual trace is dim, the most recent ~0.4 of the window is bright, and the head is a small `#E0F7FF` spark. See the marketing frames for the look.

Do not drive the strip from a pre-rendered video or from the 90-frame PNG sequence.

---

## 4. Zone colors

Source: `style-guide.md`. Live UI only — never recolor the launcher icon or the marketing hero.

| Zone | % of max HR | Hex | Default BPM at max 202 |
|---|---|---|---|
| Rest | < 60% (includes below 50%) | `#3D9BFF` | under 122 |
| Fat Burn | 60–70% | `#2EE6A6` | 122–141 |
| Cardio | 70–85% | `#FFB020` | 142–171 |
| Peak | 85–100%+ | `#FF2D6A` | ≥ 172 |

`percent = bpm / maxHr`. Treat values above 100% as Peak.

### 4.1 Max HR

```
defaultAge  = 18
defaultMax  = 220 - defaultAge    // 202
maxHr       = userOverride ?: defaultMax
```

- If Polar (or the user) later supplies a measured or manually entered max, that wins.
- Clamp a user override to something sane, e.g. 140–220, and persist it.
- Recalculate zone BPM tables when max changes; do not hard-code 122 / 142 / 172 except as the 202-based defaults shown above (integer-percent bounds: first BPM at 60%, 70%, and 85%).
- Show the active max somewhere in settings, e.g. `MAX HR 202  ·  220 − AGE`.

This document supersedes the style guide’s 200–300 ms zone lerp for the **live** screen only. Marketing stills can stay snappy.

### 4.2 Hysteresis

Flicker at a boundary (e.g. 141 ↔ 145) is worse than a slightly late zone change. Stay in the current zone until HR crosses the boundary by **1.5% of max HR** (~3.0 BPM at 202).

```
hys = 0.015 * maxHr

// leaving Fat Burn upward, into Cardio (boundary 0.70):
enter next zone when bpm >= boundary * maxHr + hys
// leaving Cardio downward, back to Fat Burn:
enter previous zone when bpm <  boundary * maxHr - hys
```

Apply the same rule at 0.60 and 0.85. The 0.50 “rest floor” in the style guide is not an extra boundary — everything under 0.60 is Rest.

Use the **smoothed display BPM** for zone decisions, not a single raw sample.

### 4.3 Crossfade

When the zone actually changes, crossfade the displayed color (heart tint, glow tint, ECG stroke, BPM numeral, zone chip fill and text) over **600 ms**, smoothstep (`u²(3−2u)`), from the *currently displayed* color to the new zone hex. If another zone change happens mid-fade, retarget from the current intermediate color and restart the 600 ms clock. Do not snap.

The zone chip label (`FAT BURN  ·  60–70%`, Rajdhani) can change at the start of the fade; the color is what must lerp.

---

## 5. Connection states

| State | When | Heart | Type / chrome |
|---|---|---|---|
| **Disconnected** | No GATT session, or the user has not started a workout. | Dim (~60% opacity). **No glow bloom.** Slow idle *breath*, not a heartbeat: scale 1.00 → 1.03 → 1.00 over ~3.5–4.0 s, ease in-out. Brand-tinted (magenta rim feel is fine) or a muted `#8B97B0`. | `DISCONNECTED`. No BPM, or an em-dash. No zone chip. |
| **Connecting** | Scan or `STATE_CONNECTING` / service discovery. | Same dim body, plus a cyan HUD arc or a gentle cyan glow breathing at ~1.2 s, no lub-dub. | `CONNECTING` in cyan (`#00E8FF`). |
| **Live** | Notifications flowing, last packet < 2.5 s. | Full pulse, §3–§4. | Polar name (`POLAR H10`) + cyan `CONNECTED` pill. Live BPM. Zone chip. |
| **Signal lost** | 5 s without a packet, contact OFF, or a dropped GATT link during a session. | Freeze or ease to the dim idle breath. Hold the last zone color at reduced opacity. No new lub-dubs. | `SIGNAL LOST` (and `RECONNECTING` if you auto-retry). Hold the last BPM in muted type, do not zero it. |

Transitions: 200–400 ms opacity fades are enough. Do not run a lub-dub on the way into signal-lost. Auto-reconnect is encouraged; when the first valid sample of a new session arrives, enter **Live** and start the scheduler cold (§2.3).

---

## 6. Accessibility: reduced motion

Respect the system animation scales **and** offer an in-app “Reduce motion” toggle.

Treat reduced motion as on when any of the following is true:

- `Settings.Global.ANIMATOR_DURATION_SCALE` or `TRANSITION_ANIMATION_SCALE` is `0`
- The in-app toggle is on
- (If you adopt a newer Compose accessibility API that exposes reduced motion, honor that too)

Under reduced motion:

- Heart stays at scale `1.0`. No lub-dub, no idle breath, no connecting shimmer.
- Glow, if shown at all, is a static low opacity.
- ECG strip is a static unit complex or a still residual trace — no sweep, no head spark.
- BPM and zone **colors still update**, instantly or with a short ~150 ms fade. The number itself must always update; that is information, not decoration.
- Do not substitute the marketing video.

---

## 7. Performance

- Decode `heart-body.png` and `heart-glow.png` once, at 512–1024 px, into GPU-backed bitmaps. Do not keep the 2048 source on the memory bus during a workout.
- Animate with a graphics layer (`Modifier.graphicsLayer { scaleX = s; scaleY = s }`, or a `RenderNode`). Never invalidate layout on each frame.
- Do not run a live Gaussian blur. The glow is pre-rendered in `heart-glow.png`; only its alpha and tint change.
- Tint with a color matrix / `ColorFilter` / multiply shader, not by reallocating a bitmap.
- Drive the pulse from vsync (`withFrameNanos` / Choreographer). 60 fps is enough; 120 fps is nice if cheap. If a frame is late, skip it — do not queue catch-up frames.
- Pause the frame loop when the screen is not visible (`Lifecycle.Event.ON_STOP`) and when the state is Disconnected with the app backgrounded.
- Parse BLE on the GATT callback thread, post a small immutable `HrSample` to the UI or a single-threaded scheduler. The callback should not allocate bitmaps or start Compose animations directly.
- The ECG path is a polyline or a `Path` rebuilt from `ecg-line.svg`; recycle the path. A 3 s window at ~3 samples/px on a phone-width strip is cheap.
- Do not compose the 90-frame marketing sequence in the live view.

---

## 8. Kit files

### Use for the live heart

| File | Role |
|---|---|
| `heart-body.png` | 2048×2048, transparent, tintable body (dark fill, white rim and circuits). Same registration as `hero-heart.png`. |
| `heart-glow.png` | 2048×2048, transparent, white soft bloom, same registration. Tint + opacity. |
| `ecg-line.svg` | Unit PQRST, `currentColor`, viewBox `0 0 1000 400`. Tile / time-map for the scope. |
| `style-guide.md` | Palette, type (Orbitron / Rajdhani / Inter), zone hex codes, screen layout. |
| `live-pulse-spec.md` | This contract. |
| `live-pulse-demo.mp4` | 15 s reference: simulated H10, HR 95 → 148 (Rest → Fat Burn → Cardio at the default max of 202), with RR jitter, 600 ms zone fades, and a 3 s scrolling ECG. Visual target only — not a runtime asset. |
| `_heart-body.svg` | Vector source for the tintable body, if you need another resolution. |

### Do not use for live sync

| File | Why |
|---|---|
| `heartbeat.mp4`, `heartbeat.gif`, `frames/frame-001.png`–`frame-090.png` | Fixed 60 BPM marketing loop. Fine for a store video or an idle easter egg, not for a connected strap. |
| `hero-heart.svg`, `hero-heart.png` | Brand magenta/cyan mark with HUD. Use on the splash, about screen, or empty state if you want the full mark — not as the tintable live heart. |
| `icon-1024.png`, `icon-512.png`, `adaptive-icon-*.png` | Launcher only. Do not recolor by zone. |

### Compose-shaped layer tree (informative)

```
Box(Void) {
    Image(heart-glow, colorFilter = tint(zoneColor), alpha = glowAlpha,
          Modifier.graphicsLayer { scaleX = s; scaleY = s })
    Image(heart-body, colorFilter = multiply(zoneColor),
          Modifier.graphicsLayer { scaleX = s; scaleY = s })
    Text(bpm, Orbitron, color = zoneColor)
    ZoneChip(label, zoneColor)
    EcgStrip(beats, zoneColor)   // path from ecg-line.svg
}
```

`preview.png` is still the right contact sheet for the static kit. `live-pulse-demo.mp4` is the right preview for this behavior.

---

## 9. Acceptance checks

- At a steady 60 BPM with RR present, you feel a distinct lub then a smaller dub, then a rest, not a sine “breath.”
- At ~148 BPM (cardio at the default max of 202), the pulse is faster, the two peaks may sit closer (compression), and the ECG strip is visibly denser.
- Crossing 122, 142, and 172 BPM (at max 202) changes the zone only after hysteresis, then the heart, number, chip, and ECG lerp over ~600 ms.
- Pulling the strap off, or walking out of range, reaches **signal lost** within ~5 s and does not keep inventing confident beats.
- With “Remove animations” / animator duration scale 0, the heart is static, the BPM number still updates, and zone colors still change.
- The launcher icon is still the brand magenta/cyan mark.
