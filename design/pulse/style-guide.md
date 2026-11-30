# PULSE — Visual Style Guide

Design kit for the PULSE Android heart-rate app: a Bluetooth companion for a Polar chest strap that shows live heart rate and workout history.

The look is **neon cyber on a void-black field**. The brand mark is a magenta heart with cyan circuit traces and a single ECG complex running through it. In the live UI, the heart, the BPM numeral, and the ECG trace tint to the active training zone.

Working title for the visual system: **PULSE**.

---

## Color palette

| Token | Hex | Use |
|---|---|---|
| Void | `#05070C` | App background, video background, icon edge |
| Panel | `#0A1020` | Cards, history rows, sheets |
| Panel 2 | `#121A2E` | Raised controls, selected cards |
| Grid | `#1A2744` | Hairline dividers, HUD ticks |
| Magenta | `#FF2D6A` | Brand heart, peak zone, primary glow |
| Magenta dim | `#B81E4A` | Pressed / dimmed magenta |
| Cyan | `#00E8FF` | Circuits, ECG, “connected” state, secondary glow |
| Cyan dim | `#0891B2` | Idle ECG residual, secondary labels |
| Violet | `#8B5CFF` | Sparse HUD accents, background bloom |
| Highlight | `#E0F7FF` | ECG head, inner rim catch-light |
| Text | `#E8EEF8` | Primary text |
| Text secondary | `#8B97B0` | Labels, timestamps |
| Text muted | `#556074` | Axis labels, disabled |

Do not place the neon heart or cyan traces on a light or white background. The glow is designed for dark surfaces only. If a light context is unavoidable (a notification on a white shade, a store screenshot with a pale mat), sit the mark on a void rounded tile first.

---

## Typography

All three faces are free [Google Fonts](https://fonts.google.com).

| Role | Face | Weights | Notes |
|---|---|---|---|
| Live BPM and other numerals | **Orbitron** | 500, 700 | The hero number. Tabular, wide tracking at small sizes, tight tracking at display sizes. Never italic. |
| Section titles, zone names, caps labels | **Rajdhani** | 500, 600, 700 | Use Title Case or small caps-style uppercase with letter-spacing (~0.08–0.14em). |
| Body, history rows, settings | **Inter** | 400, 500, 600 | UI workhorse. 15–17px body on phone. |

Example stack in CSS:

```css
@import url("https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600&family=Orbitron:wght@500;700&family=Rajdhani:wght@500;600;700&display=swap");

:root {
  --font-numeral: "Orbitron", sans-serif;
  --font-label: "Rajdhani", sans-serif;
  --font-body: "Inter", system-ui, sans-serif;
}
.bpm { font-family: var(--font-numeral); font-weight: 700; letter-spacing: -0.04em; }
.label { font-family: var(--font-label); font-weight: 600; letter-spacing: 0.12em; text-transform: uppercase; }
```

On Android, ship the variable (or static) TTF/OTF files with the app. Do not silently fall back to Roboto for the BPM number.

---

## Heart-rate zones

Four zones, expressed as a percentage of max HR. A common estimate of max HR is `220 − age`; if Polar (or the user) supplies a measured max, use that instead. Values are typical training-zone bands, not medical advice.

| Zone | % of max HR | Hex | UI treatment |
|---|---|---|---|
| Rest | 50–60% of max HR | `#3D9BFF` | Cool blue. Recovery, warm-up, idle watch face. |
| Fat Burn | 60–70% of max HR | `#2EE6A6` | Mint green. Endurance / fat-oxidation band. |
| Cardio | 70–85% of max HR | `#FFB020` | Amber gold. Aerobic / tempo work. |
| Peak | 85–100% of max HR | `#FF2D6A` | Brand magenta. Threshold and max efforts. |

Live-UI recoloring:

- The **marketing / launcher heart** always stays brand magenta + cyan. Do not recolor the app icon or the hero mark by zone.
- Inside a workout, the **live heart**, the **BPM numeral**, the **zone chip**, and the **ECG trace** all take the active zone hex, with a matching softer glow.
- The zone chip label is Rajdhani, e.g. `CARDIO  ·  70–85%`.
- Transitions between zones should be a short color lerp (~200–300 ms), not a snap.

---

## Usage notes

1. **Source of truth for the mark** is `hero-heart.svg`. Export PNG from the SVG (or use the 2048 px PNG already in this kit). Do not redraw a generic emoji heart.
2. **Transparent PNGs** have a real alpha channel. Composite them on `#05070C` or on `adaptive-icon-background.png`. Do not flatten onto white, and do not add a drop shadow — the neon bloom *is* the shadow.
3. **App icon** (`icon-1024.png`, `icon-512.png`) is full-bleed. Let the platform mask it. The heart is sized so it still reads after a squircle or circle crop.
4. **Adaptive icon.** Layer `adaptive-icon-foreground.png` over `adaptive-icon-background.png`. Important content (the heart body, not the outer bloom) sits inside the center 66% safe zone. Do not put type on the foreground.
5. **Heartbeat loop** is 3.0 seconds at 30 fps (90 frames), three lub-dubs at 60 BPM, plus a scope-style ECG sweep that wraps seamlessly. Use `heartbeat.mp4` on dark screens, `heartbeat.gif` where video is awkward, and `frames/frame-001.png`–`frame-090.png` (1080×1080, transparent) if you need to composite the pulse over a custom background or in a Lottie/Remotion timeline.
6. **Glow budget.** Magenta and cyan blooms should feel expensive, not noisy. One tight highlight stroke + one soft bloom is enough. Avoid stacked rainbow glows.
7. **Connected state** uses cyan (`CONNECTED` on Polar H10). Disconnected uses muted text and a dimmed heart with no bloom.
8. **Contrast.** Body text `#E8EEF8` on `#05070C` or `#0A1020` only. Do not run secondary gray over magenta fills; use void or white-tint text on zone chips.
9. **Safe motion.** The pulse is a scale of about ±9% on the lub and ±5% on the dub. Do not exceed that on the live screen — it should feel like a heartbeat, not a bounce.

---

## Screen mock (live workout)

A single primary screen, dark and uncluttered:

- **Top.** Clock / system status. Polar device name in Orbitron or Rajdhani (`POLAR H10`) with a cyan `CONNECTED` pill on the right. A dim Bluetooth mark is optional; the pill is enough.
- **Center.** The neon heart, breathing with the lub-dub pulse. Below it, the live BPM in Orbitron 700, very large (roughly 72–96 sp), tinted to the current zone. A small `BPM` caption in Orbitron 500 sits under the number. Under that, a zone chip (`CARDIO  ·  70–85%`) in the zone color at low fill opacity.
- **ECG strip.** A full-width scope under the chip: residual dim trace, bright head, fading trail. One sweep every 3 seconds matches the brand loop; in production you can drive the waveform from real R-R intervals.
- **Stats row.** Three figures — `TIME`, `KCAL`, `AVG` — Rajdhani labels over Orbitron values.
- **History peek.** A `RECENT` label and two rounded `#0A1020` rows (session title + average HR in cyan) as a teaser; a full history screen can extend this list with date, duration, zone split, and a sparkline in the zone color.
- **No light chrome, no material-grey cards, no stock red heart icons.**

A still of this layout is on the right of `preview.png`.

---

## File list

| File | What it is |
|---|---|
| `hero-heart.svg` | Vector hero mark, transparent, 1024 viewBox |
| `hero-heart.png` | Raster hero, 2048×2048, real alpha |
| `heartbeat.mp4` | 3.0 s seamless loop, 1080×1080, H.264, void background |
| `heartbeat.gif` | Same loop, 512×512, 30 fps, infinite |
| `frames/frame-001.png` … `frame-090.png` | Transparent 1080×1080 PNG sequence |
| `icon-1024.png` | Launcher / store icon, 1024×1024 |
| `icon-512.png` | 512×512 icon |
| `adaptive-icon-foreground.png` | Adaptive foreground, 1024×1024, transparent |
| `adaptive-icon-background.png` | Adaptive background, 1024×1024, opaque |
| `preview.png` | Contact sheet of the whole kit |
| `style-guide.md` | This document |
| `build_kit.py` | Regenerator |

---

## Regeneration

```bash
python3 /workspace/hr-app-art/build_kit.py
```

Requires `rsvg-convert` (librsvg), `ffmpeg`, Python 3 with Pillow and NumPy, and the Orbitron, Rajdhani, and Inter faces (already present on this machine under `/usr/share/fonts/truetype/sand-box/google/`).
