# Charge Scope

<p align="center"><img src="docs/logo.svg" alt="Charge Scope logo" width="160"></p>

**A clean, private Android monitor for USB charging power, charging protocol and USB data links.**

Charge Scope shows what your phone's battery and USB port are actually doing: net battery charging wattage, cell voltage and current, temperature, charger-side limits, whether PPS / Quick Charge / USB PD is active (or an explicitly labelled guess when the kernel hides it), and the data-side USB connection (MTP, PTP, ADB, tethering, data role and link speed when exposed). A second pane turns recent readings into a few simple history graphs.

For **real protocol detection** on locked-down phones like Pixel, Charge Scope can optionally read kernel charger and USB nodes through a [Shizuku](https://shizuku.rikka.app/) helper running as ADB shell or root — no computer or root required for the core app.

No ads, no analytics, no `INTERNET`, no runtime permissions. Free software under **GPL-3.0-or-later**.

| Live | History | About |
| --- | --- | --- |
| ![Live pane](docs/screenshots/live.jpg) | ![History pane](docs/screenshots/history.jpg) | ![About sheet](docs/screenshots/about.jpg) |

*Screenshots from a Pixel 8a on Android 17 connected to a PC USB data port with the optional Shizuku helper active (shell, UID 2000). The protocol card shows a direct **USB SDP** reading, USB INPUT shows real VBUS / input current / input power, and USB DATA shows **USB 2.0 · 480 Mbps · High Speed** from the hidden `UsbManager.getUsbBandwidthMbps()` API. Without Shizuku the protocol card shows an amber **EST.** guess and link speed says **Not exposed**.*

## Features

- **One big number:** net battery power in watts (voltage × current at the cell), with direction, charging state and plug source.
- **Charging protocol card:** PPS, Quick Charge and USB PD states, plus the overall negotiated mode.
  - When kernel nodes are readable (directly or through the optional Shizuku helper), it shows direct readings (`Active` / `Not active`) with evidence.
  - When they are not, it shows an amber **`EST. …`** guess with Likely / Possible / Unlikely labels and the reasoning. Guesses are never presented as readings.
- **Optional real detection via Shizuku:** with Shizuku running (ADB shell or root/Sui), a small privileged helper reads `power_supply` nodes for real PPS / Quick Charge / USB PD states, charger VBUS, input current, input power and kernel limits. On Pixel this turns the protocol card from an amber estimate into green direct readings. Setup is guided from the About sheet.
- **USB data card:** detects a data connection to a host such as a PC using Android's sticky USB state broadcast; shows active modes/functions (MTP, PTP, ADB, RNDIS/NCM tethering, UVC, MIDI, …), data role, and USB generation/link speed when kernel UDC nodes or the hidden `UsbManager` bandwidth API are available through the helper.
- **Battery numbers:** voltage, current, level, temperature, time to full, average current, health, technology, cycle count, remaining energy and charge counter.
- **USB input numbers:** charger VBUS voltage, input current, input power, reported charger limit, kernel input current/power limits.
- **History pane:** 5 minute / 15 minute / 1 hour windows with battery power, voltage, current and temperature charts, plus Now / Peak / Average power for the selected window. One sample is stored every two seconds; the most recent hour is kept locally.
- **About & settings sheet:** explanation of data sources, raw protocol and USB evidence, a polarity-invert switch for ROMs that reverse current sign, developer credit and license link.
- **Privacy by design:** no `INTERNET`, no location, no foreground service, no runtime permissions, no ads, no analytics. History stays in the app's private storage. The optional Shizuku dependency declares a signature-level manager permission used only to talk to the Shizuku app; nothing is granted unless you approve Charge Scope inside Shizuku.

## Install

Requirements: Android 8.0 (API 26) or newer. Developed and tested on a Google Pixel 8a running Android 17.

Build the debug APK (see below) and install it with ADB:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio (Ladybug or newer) and press **Run**.

### Install the latest CI build

Every push to `main` builds and tests the debug APK, uploads it as a workflow artifact and refreshes the [`ci-latest` prerelease](https://github.com/arfoll/charge-scope/releases/tag/ci-latest) with `charge-scope-latest.apk`. With your phone connected over USB and `gh` + `adb` installed:

```sh
scripts/install-latest.sh           # download the latest published APK and install it
scripts/install-latest.sh --build   # trigger a fresh CI build, wait, then install
```

If more than one device is attached, set `ANDROID_SERIAL` to choose one. The script launches the app after installing.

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

A CI workflow at `.github/workflows/android.yml` runs the unit tests, builds the debug APK and uploads it as a workflow artifact on every push and pull request. On pushes to `main` (and manual `workflow_dispatch` runs) it also publishes the APK to the rolling `ci-latest` prerelease, which `scripts/install-latest.sh` downloads and installs over ADB.

## How the readings work

| Reading | Source | Notes |
| --- | --- | --- |
| Power, voltage, current, level, temperature, status, health, cycle count | `BatteryManager` / `ACTION_BATTERY_CHANGED` | Public Android API. Battery power = cell voltage × current entering the cell (positive = charging, negative = discharging). It is net battery power, not wall-adapter draw. |
| Charger VBUS, input current, input power, kernel limits | `/sys/class/power_supply` (directly or via Shizuku helper) | Best effort. Absent to the app process on most retail builds because SELinux blocks the nodes. The optional Shizuku helper reads them as shell/root and returns a `CSK1` snapshot. Unit heuristics accept µV/mV, µA/mA and µW/mW. |
| Reported charger limit | Hidden AOSP battery extras + kernel fallback | Best-effort `max_charging_voltage` / `max_charging_current` hints (also visible in `dumpsys battery`). Not negotiated values. |
| PPS / Quick Charge / USB PD (direct) | Kernel `usb_type`, `real_type`, `charger_type`, `type`, `online`, `pps_active`, `pd_active` | Only labelled `Active` when those nodes actually say so. The Shizuku helper reads the same nodes with shell/root identity. |
| PPS / Quick Charge / USB PD (estimate) | Heuristic in `ProtocolEstimator` | Shown only when no direct conclusion is possible. Uses charging power, VBUS/limit hints, current limit and whether a USB data host is attached. Always marked `EST.`. |
| USB data mode and functions | Sticky `android.hardware.usb.action.USB_STATE` broadcast | Extras such as `connected`, `configured`, `host_connected`, `unlocked`, `mtp`, `ptp`, `adb`, `rndis`, `ncm`, `midi`, `uvc`, `audio_source`, `accessory`. |
| USB link speed / generation and data role (direct) | `/sys/class/udc/<name>/current_speed`, `/sys/class/typec/port0/data_role`; fallback hidden `UsbManager.getUsbBandwidthMbps()` | Read through the Shizuku helper when the OS allows it. Speed is never guessed: when both the sysfs nodes and the hidden system API are unavailable, the card says **Not exposed**. |

### How the protocol guess works

When kernel protocol data is unavailable, Charge Scope attaches a clearly-marked estimate to the wired-charger state:

- **Low power (< 10 W) with no high-voltage hint:** basic 5 V charging — PPS, Quick Charge and PD all **Unlikely**. An active USB data host and a 5 V-class reported limit strengthen this.
- **High voltage that matches a standard fixed rail** (about 9, 12, 15, 20, 28, 36 or 48 V): **USB PD Likely**, PPS and Quick Charge **Possible**. On a port with an active USB data host, PPS and Quick Charge become **Unlikely**. A reported current limit above 3.25 A points to PPS / high-current PD instead.
- **High voltage that does not match a fixed rail** (for example ~8.4 V): programmable supply — **PPS / USB PD Likely**, Quick Charge **Possible**.
- **10–18 W with a 5 V limit:** "5 V high current" — PPS/PD **Possible**, Quick Charge **Unlikely**. Without a limit: "Fast charging" — all three **Possible**.
- **≥ 18 W with a 5 V limit:** likely a 5 A USB PD or PPS contract. Without a limit: USB PD **Likely**, PPS/QC **Possible**.
- **Battery full or no data:** returns an **Unclear** estimate rather than pretending to know.

These are heuristics. A 9 V fixed rail from a USB-A Quick Charge charger can look identical to USB PD without kernel data, which is why the card always says it is estimating and shows the per-protocol confidence.

### Real detection with Shizuku (optional, uses non-public interfaces)

On a stock Pixel 8a (and many other retail Android phones), SELinux denies normal apps access to `/sys/class/power_supply`, `/sys/class/udc` and `/sys/class/typec`. There is no public Android API for charger negotiation or USB link speed. Without help, Charge Scope falls back to clearly labelled **EST.** guesses and **Not exposed** labels.

Because you are comfortable with non-public interfaces, Charge Scope can go further through **Shizuku**:

1. Install Shizuku from [shizuku.rikka.app](https://shizuku.rikka.app/download/), or use **Sui** (Magisk) if the device is rooted.
2. Start Shizuku. On Android 11+ non-rooted devices this uses Wireless debugging on the phone; root users can start it directly. Shizuku must be restarted after a reboot unless it is started as root/Sui.
3. Open Charge Scope → gear icon → **REAL DETECTION VIA SHIZUKU (OPTIONAL)** → **Grant access**.
4. Once the card says **ACTIVE**, the app binds a small read-only helper service (`IChargeKernelService`) that runs under Shizuku's identity — UID 2000 (ADB shell) or UID 0 (root/Sui). It returns a base64 `CSK1` dump of selected kernel attributes and the About sheet records the privileged source in the evidence list.

What the helper unlocks:

- **Direct PPS / Quick Charge / USB PD states** from `usb_type`, `real_type`, `charger_type`, `online`, `pps_active` and `pd_active`. On a Pixel connected to a PC SDP port, `usb/usb_type = Unknown [SDP] CDP DCP` becomes a green direct `USB SDP` reading instead of an estimate. With a PPS charger, the bracketed `[PD_PPS]` token is read directly.
- **Real charger-side measurements:** VBUS (`usb/voltage_now`), input current (`usb/current_now`), input power, reported voltage/current maxima and kernel input limits.
- **USB link speed and Type-C data role.** The helper first reads UDC/Type-C nodes if the backend can access them (for example Shizuku started as root/Sui). If the UDC speed is unavailable, it makes a **best-effort reflective call to the hidden/system `UsbManager.getUsbBandwidthMbps()`** from inside the privileged process. On the test Pixel 8a (Android 17, Shizuku shell UID 2000) this hidden API worked and reported `480`, which appears as **USB 2.0 · 480 Mbps · High Speed** — matching the host-side USB link. If a build lacks that API/enabled flag or permission, the app still reports **Not exposed** rather than guessing.
- **No hidden APIs in the app process:** all non-SDK calls (the `USB_STATE` broadcast extras, the Shizuku UserService, the optional `UsbManager` reflection) live in the helper or use broadcast extras; the app itself keeps no `INTERNET` permission and no runtime permissions.

Observed on the test Pixel 8a (Android 17) with Shizuku v13.6.0 started over ADB shell:

- SELinux denied the app process everything, so before Shizuku the protocol card showed an amber estimate and USB DATA showed **Not exposed**.
- With Shizuku active (shell, UID 2000), `usb/usb_type = Unknown [SDP] CDP DCP` became a direct green **USB SDP** reading (`usb/online = 1`), and USB INPUT filled in real values: **4.60 V VBUS**, **~1.26 A input current**, **~5.8 W input power**, **0.50 A** kernel input current limit.
- `/sys/class/udc` and `/sys/class/typec` remained blocked even for the shell helper, but the hidden `UsbManager.getUsbBandwidthMbps()` call worked inside the helper and returned `480`, so USB DATA showed **USB 2.0 · 480 Mbps · High Speed**. That matched the host-side USB link speed. On builds/backends where the hidden API is absent or denied, speed stays **Not exposed**; root/Sui can also unlock the UDC nodes directly.

Other limitations:

- The helper is read-only, bound only to the Charge Scope app process (`daemon(false)`), and unbound when the ViewModel is cleared. It never writes to kernel nodes.
- Shizuku must be installed separately; Charge Scope links to it in the About sheet and remains fully usable without it.

Without Shizuku, direct values still appear automatically on devices or custom ROMs where app-side kernel reads are permitted.

## Project layout

```
app/src/main/java/dev/chargescope/app/
  MainActivity.kt              Edge-to-edge single-activity entry point
  data/
    BatteryRepository.kt       Combines BatteryManager, kernel probe and USB probe
    ChargeModels.kt            Snapshot, sample, plug and status models
    HistoryStore.kt            Ring-buffer persistence (atomic binary file)
    KernelDump.kt              CSK1 dump codec/collector + DumpSysfsReader for privileged reads
    Privileged.kt              Shizuku bridge state and PrivilegedKernelSource interface
    ProtocolDetector.kt        Direct protocol classification from kernel values
    ProtocolEstimator.kt       Clearly-labelled heuristic guesses
    Sysfs.kt                   Unit-tolerant sysfs parsing and kernel probe
    UsbData.kt                 USB data models
    UsbDataProbe.kt            Sticky USB_STATE broadcast + UDC/Type-C sysfs + hidden-API mapping
  privileged/
    ChargeKernelService.kt     Optional Shizuku UserService (shell/root kernel reader)
    ShizukuKernelBridge.kt     Availability, permission, helper binding and CSK1 retrieval
  ui/
    ChargeViewModel.kt         Polling (1 s), sampling (2 s), history, polarity, Shizuku bridge
    ChargeScopeApp.kt          Header, two-pane tab/pager, about sheet wiring
    LiveScreen.kt              Number tiles and cards
    HistoryScreen.kt           Window selector, summary, chart cards
    AboutSheet.kt              Settings, Shizuku card, evidence, data sources, developer credit
    components/                Hero, protocol card, USB data card, metrics, charts
    theme/                     Dark instrument-panel palette and typography
  util/                        Formatting helpers
app/src/main/aidl/             IChargeKernelService.aidl for the Shizuku helper
app/src/test/                  JVM unit tests (85 tests)
```

## Testing

```sh
./gradlew testDebugUnitTest
```

Unit tests cover protocol classification, the estimation rules, unit-tolerant sysfs parsing, history persistence, USB speed parsing (including the hidden `UsbManager` bandwidth mapping), USB data presentation, the `CSK1` privileged kernel dump codec/collector, a Pixel-derived SDP/PPS fixture and number formatting/polarity inversion.

The Shizuku helper itself is an Android UserService and needs a device with Shizuku for an end-to-end test; its data path (collector → codec → reader → probes) is covered by the JVM tests.

## Contributing

Issues and pull requests are welcome. Please keep the core promises intact: no `INTERNET`, no ads/analytics, and any guessed value must be visibly marked as an estimate.

## Credits

Designed, built and maintained by **Brendan Le Foll** ([@arfoll](https://github.com/arfoll)).

## License

Copyright (C) 2026 Brendan Le Foll.

Charge Scope is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the [GNU General Public License v3](LICENSE) for details.

SPDX-License-Identifier: `GPL-3.0-or-later`
