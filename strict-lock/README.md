# StrictLock

A timed focus lock for one phone, a Samsung Galaxy S25 on Android 17. You pick the apps you
need, choose 5 minutes to 3 hours, and until the time is up anything else is covered and the
Focus screen comes back.

It is an ordinary app: not a launcher, no device owner, Shizuku, root or accessibility
service. That keeps your phone safe and also limits how strict it can be. The honest list is in
[Known ways around the lock](#known-ways-around-the-lock).

**This is stage 1.** It has an "End test lock" button that ends any lock after a 60-second wait.
Stage 2 replaces it.

## Install

Download `StrictLock.apk` from the
[strict-lock-latest release](https://github.com/manan123dd4-gif/my-android-apps/releases/tag/strict-lock-latest)
on the phone and open it. Every build is signed with the same key, so a newer one installs over
the older one. Do not install files from the workflow's artifacts; those are unsigned or for the
emulator.

If Samsung's Auto Blocker stops the install, it has to be off while you install.

## First run

A lock cannot start until all four lines of the checklist are done.

1. Usage Access
2. Display over other apps
3. Notifications
4. Battery set to Unrestricted

**A switch is greyed out?** Android holds back the first two for apps installed from a file. Try
the greyed-out switch once, open App info for StrictLock, tap the three dots at the top right,
tap **Allow restricted settings**, confirm, then switch it on.

## Permissions

There is no internet permission, so nothing can leave the phone. The build fails if any
permission is added to this list by accident.

| Permission | Why |
| --- | --- |
| `PACKAGE_USAGE_STATS` (Usage Access) | See which app is in front |
| `SYSTEM_ALERT_WINDOW` (display over other apps) | Draw the cover, and be allowed to bring the Focus screen forward |
| `POST_NOTIFICATIONS` | The permanent notification with the time left |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the lock running |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Show the system's battery question from the checklist |
| `RECEIVE_BOOT_COMPLETED` | Carry on after a restart |
| `QUERY_ALL_PACKAGES` | List your apps, and recognise call, alarm, keyboard and emergency screens so they are never blocked |
| `app.strictlock.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Added by an Android library. It stops other apps from sending messages to this one |

## How it works

- **Finding the app in front.** While the screen is on, the service reads Usage Access events
  four times a second. It rests while the screen is off.
- **Blocked app, Settings, app info, uninstall.** A full-screen cover goes up first, then the
  Focus screen is brought to the front. Some system pages hide overlays, which is why both happen.
- **Home and recent apps.** The Focus screen is brought back. The Samsung home screen stays your
  default.
- **Something StrictLock cannot see.** If nothing is in front for two and a half seconds as far as
  Usage Access shows, the Focus screen comes back.

### Timer rules

- Time is counted with time since boot, never the wall clock.
- The remaining time, planned end and boot count are saved at the start, every 30 seconds while
  the screen is on, when the screen goes off, at shutdown and on every change. The phone sleeps
  while the screen is off, so there is no 30-second save then.
- After a restart the lock uses the smaller of the saved remaining time and the time left until
  the planned end. If the clock was changed during the lock, only the saved time counts, minus the
  time the phone has been on since the restart. From that change on, the time is saved every 5
  seconds, so a sudden restart cannot add time. A change means more than 5 seconds, so automatic
  corrections do not count.
- Remaining time only goes up when you extend. The total, counting time already passed, never
  goes above 3 hours.

### Always allowed

The default phone app, contacts and default messages app are found from Android's own settings
and cannot be removed. The call screen, alarm clock, keyboard, system screens, permission
questions, the lock screen and emergency information are never blocked.

During a call there is never a cover. While a call rings, nothing at all is moved. During a phone
call a blocked app still gives way to the Focus screen, and the call goes on.

### When a lock ends

- The time is up. This needs no internet and works with the screen off.
- The saved data is damaged. The file has a checksum and is read back at each save.
- Usage Access or display over other apps is switched off. The lock cannot work without them.
  If only notifications or the battery setting change, the lock goes on and the Focus screen
  says so.
- StrictLock crashes three times within 5 minutes.
- You press "End test lock" and wait 60 seconds (stage 1 only).

## Known ways around the lock

A normal app can react to what you open. It cannot stop the phone from opening it. Expect a
blocked app to show for a fraction of a second before the cover.

| Way | What happens |
| --- | --- |
| **"End test lock"** | Ends any lock after 60 seconds. Stage 1 only |
| **Safe mode** | Android does not run installed apps in safe mode, so there is no lock, and StrictLock can be uninstalled there |
| **A computer with USB debugging on** | `adb` can stop or uninstall StrictLock |
| **Secure Folder, Dual Messenger, work profile** | These run as a separate user that Usage Access does not show. StrictLock only notices that nothing it knows is in front, and brings Focus back after about 2.5 seconds, again and again |
| **Pop-up view** | Seen like any other app. It can float above the Focus screen, so the cover stays on until it is closed. "Lift for 4 seconds" lets you close it, once every 30 seconds, and shows the app for that time |
| **Split screen** | Seen, because both halves are in front. Covered as soon as one half is blocked |
| **Edge panel** | An app opened from it is caught. The panel itself is a system window, so tools inside it stay usable |
| **Recent apps** | Counts as the home screen, so Focus comes back. Previews are visible for a moment |
| **Picture-in-picture** | A blocked app's floating window is pushed out by opening another one for a moment. If that fails three times in a row it stays |
| **Internet calls** | During a WhatsApp or similar call StrictLock cannot tell which app holds the call, so only Settings and uninstall stay closed |
| **An app that keeps the phone in call mode** | Same effect as an internet call for as long as it does so |
| **Allowed apps that contain a browser or a store** | StrictLock sees the app, not the page inside it. App stores can uninstall StrictLock and carry a warning in the list |
| **System apps with no icon** | Allowed, because photo and file pickers are among them. A built-in video player or phone search without an icon stays usable too |
| **Camera from the lock screen** | Anything that opens on top of the lock screen is left alone, because covering it could hide a call or an alarm |
| **Samsung home screen, uninstall by long press** | Focus normally comes back first. A very fast tap may win |
| **Just after a restart** | Between unlocking and Android starting the service there can be a short gap |
| **Sound** | Music or a podcast from a blocked app can go on playing behind the Focus screen |
| **Smart watch, tablet, laptop** | Not covered |

## What is tested, and what is not

**On every build:** 73 unit tests cover the timer, saving, restart, clock changes, damaged data,
lost permission, always-allowed apps, crashes and the blocking decisions. Then a script uses the
real app on an Android 16 emulator: Home, Back and recent apps, a blocked app, Settings, app info,
uninstall, a floating window, quick settings, an incoming and an active call, a moved clock, a
killed app, a phone restart, damaged data, a removed permission, three crashes, the test button,
and a full 5-minute lock with the screen off.

**Not tested:**

- Anything on a real phone, or on Samsung's One UI
- Android 17. GitHub's Android 17 emulator crashes in its own graphics code, with or without this app
- Split screen, pop-up view, Edge panel, Secure Folder and Dual Messenger
- Samsung's phone, clock, messages, SOS and medical information screens
- Real emergency calls. Do not test those by calling an emergency number
- WhatsApp and other internet calls, and calls with the phone on silent
- "Allow restricted settings", Auto Blocker and Samsung's battery management
- Battery use over a long lock

The steps to try on the phone are in [docs/PHONE-TEST.md](docs/PHONE-TEST.md).

## Build

GitHub Actions does everything in
[`strict-lock.yml`](../.github/workflows/strict-lock.yml), only when this folder or that file
changes:

1. run the tests, check the app and build an unsigned APK
2. try the lock on an Android emulator
3. on `main` only, sign the APK and publish it

How to create, store and back up the key: [docs/SIGNING.md](docs/SIGNING.md).

| Folder | What is in it |
| --- | --- |
| `core` | Timer, restart, storage and blocking rules, with no Android code, and their tests |
| `app` | Screens, service and the Android side of blocking |
| `e2e-victim` | A stand-in blocked app for the emulator test. Never published |
| `ci` | The emulator test and the list of expected permissions |

All blocking sits behind one interface, `AppBlocker` in `core`. The lock service knows nothing
else about it.

To run the tests on your own computer you need Java 21 and the Android SDK:
`./gradlew :core:test`.
