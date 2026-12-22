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
DataStore. Blocked apps are stored in Room. New-app approval appears inside the app, with no notification.
After a reboot Android restarts the accessibility service itself, and a boot receiver restores the saved block list.
An ordinary app cannot prevent its own uninstall or force-stop. Uninstalling it or clearing its data erases all records.
V2 tests are NOT RUN: block, uninstall, reinstall, reboot, check other apps still open.

## Tests (NOT RUN yet)
1 Install. 2 Enable Accessibility. 3 Games listed. 4 Select Subway Surfers. 5 Block. 6 Open it.
7 Block screen appears. 8 WhatsApp works. 9 Reboot, still blocked. 10 Disable, game opens.

## Signing
Every build is signed with app/gameguard.p12 (in the repository), so updates install over each other.

## Remote control (V3)
1. console.firebase.google.com: create a project, add an Android app with package com.gameguard.
2. Put google-services.json in app/.
3. Authentication: enable Anonymous. Firestore: create a database, paste firestore.rules in Rules, Publish.
4. Same APK on both phones; choose the role in the Remote tab. Both need a PIN.
Commands arrive only while Accessibility is on and the phone is online. Android or the phone maker may delay them.
A restart or Accessibility restart ends a temporary unlock. "Block now" switches the local schedule off.
Block/unblock apply to the whole list saved on the protected phone. NOT TESTED.

## V4
Republish firestore.rules. Update BOTH phones. One remote schedule (overnight supported). BLOCK ALL overrides the schedule until UNBLOCK ALL or a new schedule. A restart ends a temporary unlock. None of the V4 test list has been run.

## Uninstall protection (optional, Status tab)
Turns on Android Device Admin: uninstalling then needs "Settings > Security > Device admin apps > Game Guard > Deactivate" first.
This is friction, not a guarantee: deactivating needs no PIN of ours, only confirmation in system Settings. A determined user can still remove it.
