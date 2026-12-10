# Track My Focus — POC 0.1.1
Owner-operated, visible, offline Android usage monitoring. Android 8.1+.
Install the debug APK from Actions, grant Usage Access and optional overlay/notification permissions, then start monitoring. Select an app and set a daily limit (one minute for testing). Stop monitoring from the app or persistent notification.
POC counts foreground exposure while unlocked, not actual touches. Single foreground app approximation; split screen, reboot recovery, history and PIN are not implemented. Xiaomi may stop background services; check autostart and battery settings if needed. No network permission. Debug signing may change between CI runs; uninstalling removes settings.

## 0.1.1 acceptance
- Check title and controls do not overlap system bars in portrait and landscape.
- Check permission status after returning from settings. Android battery exemption is distinct from Xiaomi No restrictions and autostart; verify those manually in app settings.
- Save Facebook at 2 minutes; confirm saved label. Stop/start for a fresh observed total, use Facebook for 1 minute (no reminder), then 2 minutes (reminder within polling tolerance). Change input without saving and verify saved label stays unchanged. Relaunch and verify saved configuration is restored.
- Check readable names in usage and reminder; unknown packages fall back to package ID. Verify dismiss and notification fallback.
- Repeat on tablet and Android 8.1/9. Debug signing may require uninstalling the previous APK.
