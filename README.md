# Network Usage Tracker

**Historical Wi-Fi and mobile-data usage monitor for Android, with Wi-Fi live tools**

Compare Wi-Fi and mobile-data totals and app usage. The live speed, SSID, signal, per-network tracking, and network-usage widgets remain Wi-Fi-specific.

## Features

### Real-time
- Live download & upload speeds (updates every second)
- Current WiFi name (SSID)
- Signal strength indicator

### Historical
- Select Wi-Fi or mobile data, then view today / week / month totals
- Per-app and system breakdown, with matching transport-specific app history
- Daily history with 36-day navigation, weekly history with up to 52 weeks of navigation, and monthly history from December 2025 when Android still retains the data

### Widgets
- Daily / weekly / monthly Wi-Fi usage widgets
- Live Wi-Fi speed widget

### Other
- Dark mode by default
- Clean Material 3 UI
- minSdk 24 (Android 7.0+)
- Uses official `NetworkStatsManager` + `TrafficStats`

## Permissions

The app needs **Usage Access** permission so it can read past network statistics and per-app data.  
You will be prompted on first launch.

## Build

### GitHub Actions
Push to `main` or run the workflow manually.  
Download the APK from **Actions → Artifacts** (`network-usage-tracker-apk`).

### Local
```bash
./gradlew assembleDebug
```

## How it works

- **Live Wi-Fi speeds** → `TrafficStats` delta every second
- **Historical Wi-Fi + mobile totals and per-app usage** → `NetworkStatsManager` (requires Usage Access)
- **SSID & signal** → `WifiManager`

## Notes

- Mobile-data statistics use Android's all-mobile-network query; SIM subscriber IDs are not collected by the app.
- Android can discard older network-statistics buckets. December 2025 is the user's phone-flash baseline, but records unavailable from Android cannot be recovered.
- Per-SSID historical tracking is limited by Android. The app's optional background tracker records Wi-Fi activity only after it is started.
- Widgets update when the system requests an update (or when you open the app).

## License

MIT
