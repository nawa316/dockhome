# DockHome

Lightweight Android launcher optimized for always-on, docked tablets (tested on Samsung Galaxy Tab A 8.0 `SM-P355`, Android 7.1.1).

## Features
- **Landscape-First + Portrait-Adaptive Layout:**
  - *Landscape:* 2-column split with large clock/date, live battery & charging widget, dock quick controls on the left, and a 4-column pinned app grid on the right.
  - *Portrait:* Compact top clock/battery/controls bar with a 3-column pinned app grid below.
- **Always-On Dock Controls:**
  - `Stay Awake` toggle (`FLAG_KEEP_SCREEN_ON`).
  - `Night Dim` toggle (low screen brightness + dark overlay).
  - Subtle anti-burn-in clock shift every minute.
- **BattGuard Integration:** Displays live battery percentage, temperature, voltage, and charging/bypass status from [BattGuard](https://github.com/nawa316/battguard), with 1-tap launch.
- **Fast Searchable App Drawer:** Long-press any app to pin or unpin it from the dock home grid.

## Build
```bash
# Set Android SDK path in local.properties: sdk.dir=/path/to/Android/Sdk
gradle :app:assembleDebug
```
