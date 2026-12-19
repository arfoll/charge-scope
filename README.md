# Charge Scope

**A clean, private Android monitor for USB charging power, charging protocol and USB data links.**

Charge Scope shows what your phone's battery and USB port are actually doing: net battery charging wattage, cell voltage and current, temperature, charger-side limits, whether PPS / Quick Charge / USB PD is active (or an explicitly labelled guess when the kernel hides it), and the data-side USB connection (MTP, PTP, ADB, tethering, data role and link speed when exposed). A second pane turns recent readings into a few simple history graphs.

No ads, no analytics, no network permission, no root. Free software under **GPL-3.0-or-later**.

| Live | History | About |
| --- | --- | --- |
| ![Live pane](docs/screenshots/live.jpg) | ![History pane](docs/screenshots/history.jpg) | ![About sheet](docs/screenshots/about.jpg) |

*Screenshots from a Pixel 8a on Android 17 connected to a PC USB data port. This phone's kernel blocks protocol nodes, so the protocol card shows an amber **EST.** guess; the USB DATA card shows the real ADB data link.*

## Features

- **One big number:** net battery power in watts (voltage × current at the cell), with direction, charging state and plug source.
- **Charging protocol card:** PPS, Quick Charge and USB PD states, plus the overall negotiated mode.
  - When kernel nodes are readable, it shows direct readings (`Active` / `Not active`) with evidence.
  - When they are not, it shows an amber **`EST. …`** guess with Likely / Possible / Unlikely labels and the reasoning. Guesses are never presented as readings.
- **USB data card:** detects a data connection to a host such as a PC using Android's sticky USB state broadcast; shows active modes/functions (MTP, PTP, ADB, RNDIS/NCM tethering, UVC, MIDI, …), data role, and USB generation/link speed when kernel UDC nodes are readable.
- **Battery numbers:** voltage, current, level, temperature, time to full, average current, health, technology, cycle count, remaining energy and charge counter.
- **USB input numbers:** charger VBUS voltage, input current, input power, reported charger limit, kernel input current/power limits.
- **History pane:** 5 minute / 15 minute / 1 hour windows with battery power, voltage, current and temperature charts, plus Now / Peak / Average power for the selected window. One sample is stored every two seconds; the most recent hour is kept locally.
- **About & settings sheet:** explanation of data sources, raw protocol and USB evidence, a polarity-invert switch for ROMs that reverse current sign, developer credit and license link.
- **Privacy by design:** no permissions at all — no `INTERNET`, no location, no foreground service, no root. History stays in the app's private storage.

## Install

Requirements: Android 8.0 (API 26) or newer. Developed and tested on a Google Pixel 8a running Android 17.

Build the debug APK (see below) and install it with ADB:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio (Ladybug or newer) and press **Run**.

## Build from source

Prerequisites:

- JDK 17
- Android SDK with Platform 35 and Build Tools 35.0.0
- `ANDROID_HOME` pointing at the SDK, or a `local.properties` file with `sdk.dir=/path/to/sdk`

```sh
git clone <your-fork-url> charge-scope
cd charge-scope
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. No extra configuration is needed; the Gradle wrapper downloads the correct Gradle version.

A CI workflow at `.github/workflows/android.yml` runs the unit tests, builds the debug APK and uploads it as a workflow artifact on every push and pull request.

## How the readings work

| Reading | Source | Notes |
| --- | --- | --- |
| Power, voltage, current, level, temperature, status, health, cycle count | `BatteryManager` / `ACTION_BATTERY_CHANGED` | Public Android API. Battery power = cell voltage × current entering the cell (positive = charging, negative = discharging). It is net battery power, not wall-adapter draw. |
| Charger VBUS, input current, input power, kernel limits | `/sys/class/power_supply` | Best effort. Absent on most retail builds because SELinux blocks the nodes from apps. Unit heuristics accept µV/mV, µA/mA and µW/mW. |
| Reported charger limit | Hidden AOSP battery extras + kernel fallback | Best-effort `max_charging_voltage` / `max_charging_current` hints (also visible in `dumpsys battery`). Not negotiated values. |
| PPS / Quick Charge / USB PD (direct) | Kernel `usb_type`, `real_type`, `charger_type`, `type`, `online`, `pps_active`, `pd_active` | Only labelled `Active` when those nodes actually say so. |
| PPS / Quick Charge / USB PD (estimate) | Heuristic in `ProtocolEstimator` | Shown only when no direct conclusion is possible. Uses charging power, VBUS/limit hints, current limit and whether a USB data host is attached. Always marked `EST.`. |
| USB data mode and functions | Sticky `android.hardware.usb.action.USB_STATE` broadcast | Extras such as `connected`, `configured`, `host_connected`, `unlocked`, `mtp`, `ptp`, `adb`, `rndis`, `ncm`, `midi`, `uvc`, `audio_source`, `accessory`. |
| USB link speed / generation and data role (direct) | `/sys/class/udc/<name>/current_speed`, `/sys/class/typec/port0/data_role` | Best effort. Speed is never guessed: Android has no public API for it, and the system API (`getUsbBandwidthMbps`) requires `MANAGE_USB`. When the kernel blocks the nodes, the card says **Not exposed**. |

### How the protocol guess works

When kernel protocol data is unavailable, Charge Scope attaches a clearly-marked estimate to the wired-charger state:

- **Low power (< 10 W) with no high-voltage hint:** basic 5 V charging — PPS, Quick Charge and PD all **Unlikely**. An active USB data host and a 5 V-class reported limit strengthen this.
- **High voltage that matches a standard fixed rail** (about 9, 12, 15, 20, 28, 36 or 48 V): **USB PD Likely**, PPS and Quick Charge **Possible**. On a port with an active USB data host, PPS and Quick Charge become **Unlikely**. A reported current limit above 3.25 A points to PPS / high-current PD instead.
- **High voltage that does not match a fixed rail** (for example ~8.4 V): programmable supply — **PPS / USB PD Likely**, Quick Charge **Possible**.
- **10–18 W with a 5 V limit:** "5 V high current" — PPS/PD **Possible**, Quick Charge **Unlikely**. Without a limit: "Fast charging" — all three **Possible**.
- **≥ 18 W with a 5 V limit:** likely a 5 A USB PD or PPS contract. Without a limit: USB PD **Likely**, PPS/QC **Possible**.
- **Battery full or no data:** returns an **Unclear** estimate rather than pretending to know.

These are heuristics. A 9 V fixed rail from a USB-A Quick Charge charger can look identical to USB PD without kernel data, which is why the card always says it is estimating and shows the per-protocol confidence.

### A note on retail devices (including Pixel)

On a stock Pixel 8a (and many other retail Android phones), SELinux denies app access to `/sys/class/power_supply`, `/sys/class/udc` and `/sys/class/typec`. Android also has no public API for charger negotiation, so direct PPS/QC/PD readings and VBUS measurements are unavailable there. Charge Scope does not hide this: it falls back to clearly labelled estimates for protocols and shows **Not exposed** for missing charger/speed values. On devices or custom ROMs where those kernel nodes are readable to apps, the direct values appear automatically.

## Project layout

```
app/src/main/java/dev/chargescope/app/
  MainActivity.kt              Edge-to-edge single-activity entry point
  data/
    BatteryRepository.kt       Combines BatteryManager, kernel probe and USB probe
    ChargeModels.kt            Snapshot, sample, plug and status models
    HistoryStore.kt            Ring-buffer persistence (atomic binary file)
    ProtocolDetector.kt        Direct protocol classification from kernel values
    ProtocolEstimator.kt       Clearly-labelled heuristic guesses
    Sysfs.kt                   Unit-tolerant sysfs parsing and kernel probe
    UsbData.kt                 USB data models
    UsbDataProbe.kt            Sticky USB_STATE broadcast + UDC/Type-C sysfs
  ui/
    ChargeViewModel.kt         Polling (1 s), sampling (2 s), history, polarity setting
    ChargeScopeApp.kt          Header, two-pane tab/pager, about sheet wiring
    LiveScreen.kt              Number tiles and cards
    HistoryScreen.kt           Window selector, summary, chart cards
    AboutSheet.kt              Settings, evidence, data sources, developer credit
    components/                Hero, protocol card, USB data card, metrics, charts
    theme/                     Dark instrument-panel palette and typography
  util/                        Formatting helpers
app/src/test/                  JVM unit tests (72 tests)
```

## Testing

```sh
./gradlew testDebugUnitTest
```

Unit tests cover protocol classification, the estimation rules, unit-tolerant sysfs parsing, history persistence, USB speed parsing, USB data presentation, number formatting and polarity inversion.

## Contributing

Issues and pull requests are welcome. Please keep the core promises intact: no network permission, no ads/analytics, and any guessed value must be visibly marked as an estimate.

## Credits

Designed, built and maintained by **Brendan Le Foll** ([@arfoll](https://github.com/arfoll)).

## License

Copyright (C) 2026 Brendan Le Foll.

Charge Scope is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the [GNU General Public License v3](LICENSE) for details.

SPDX-License-Identifier: `GPL-3.0-or-later`
