# Game Guard
## Build
- Android Studio: open this folder (JDK 17, SDK 35), then Build > Build APK.
- GitHub: push these files (including `.github`), open Actions, download `GameGuard-apk`.
- Signed release: Android Studio > Build > Generate Signed App Bundle / APK, with your own keystore.

## Setup
Install, create a PIN, turn on Accessibility for Game Guard.
Android 13+ sideloaded apps: if the switch is greyed out, open App info > menu > Allow restricted settings.

## Limits
- Users can bypass it by disabling Accessibility, force-stopping, clearing data or uninstalling.
- A game already open when a schedule starts is blocked at its next window change.
- Split-screen / picture-in-picture are not fully covered. Some phones need battery restrictions removed.
- There is no PIN recovery.

## Not included
Room/DataStore (SharedPreferences is used). New-app approval appears inside the app, with no notification.
After a reboot Android restarts the accessibility service itself, so there is no boot receiver.

## Tests (NOT RUN yet)
1 Install. 2 Enable Accessibility. 3 Games listed. 4 Select Subway Surfers. 5 Block. 6 Open it.
7 Block screen appears. 8 WhatsApp works. 9 Reboot, still blocked. 10 Disable, game opens.
