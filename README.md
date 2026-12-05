# Track My Focus — POC 0.1.0
Owner-operated, visible, offline Android usage monitoring. Android 8.1+.
Install the debug APK from Actions, grant Usage Access and optional overlay/notification permissions, then start monitoring. Select an app and set a daily limit (one minute for testing). Stop monitoring from the app or persistent notification.
POC counts foreground exposure while unlocked, not actual touches. Single foreground app approximation; split screen, reboot recovery, history and PIN are not implemented. Xiaomi may stop background services; check autostart and battery settings if needed. No network permission. Debug signing may change between CI runs; uninstalling removes settings.
