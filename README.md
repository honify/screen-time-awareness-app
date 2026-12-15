# Aware — Android screen time awareness

Aware shows today's screen time, unlock count and most-used apps when you unlock your phone. You can also review your history, set a break between sessions or pause selected apps overnight.

The app runs locally on Android 12 and newer. It needs no account, Internet access or accessibility service. It uses Kotlin, Jetpack Compose, Room, Flow and WorkManager. The app ID is `dev.honify.aware`.

<!-- Add screenshots here using relative links to files in docs/screenshots/. -->

## Try the app

Open [Aware APK in GitHub Actions](https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml) and sign in to GitHub. Select a successful main build and download **Aware-APK** from Artifacts. Extract the archive before installing. The archive includes the APK, a SHA-256 checksum and its permissions. Artifacts expire after 30 days or earlier if the repository retention policy requires it.

**Test builds use a temporary debug signing key.** Different runs can produce incompatible signatures. If you already use Aware, export your history before switching builds. For repeat installs, build on the same computer and keep the same local signing key.

On a computer with Android Platform Tools, enable USB debugging temporarily, connect the phone and accept the device prompt. From the extracted folder run

```sh
adb devices
adb install -r Aware.apk
```

Disable USB debugging afterwards. If Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, check the signing key. Uninstalling the app deletes its local history.

## Start tracking

1. Give Aware Usage data access in Settings. Android may restrict special access on sideloaded apps. Check the source and signature before granting special access.
2. Allow Appear on top for automatic summaries. Notifications show the ongoing service. **Use reports only** skips the overlay.
3. Choose **Enable dashboard** to start the listener. The first import runs in the background. Lock the phone and then unlock it. Continue dismisses the dashboard. Use Settings → Test popup to exercise the same window without recording an unlock. The line underneath shows the most recent popup event.
4. On Galaxy phones, review App info → Battery → Unrestricted, and Battery → Background usage limits → Never auto sleeping apps. Menu names vary by One UI version.
5. Check Settings inside Aware for access, listener state, last sync and interruptions. Open Aware after a force-stop or revocation and grant missing permissions again. Reboot recovery may start after the first unlock. Android and sensitive apps can suppress overlays. Calls may also suppress them. There is no attempt to bypass authentication, secure screens, or user stops.

## Focus

Both controls are opt-in. Enable the dashboard first. Reports-only mode stops both controls. No extra Android permissions are needed.

- Under **Focus → Between sessions**, choose **Strict** and start with 15 minutes. Swipe across the interval options for 20, 30 and up to 120 minutes. Each normal screen-off starts a break. Early unlocks show the remaining time without restarting it, even if you lock again. A new session starts when the break is over and you are using the phone. The optional maximum session starts a break while the screen is still on. Mindful mode lets you end a break after a 10-second pause.
- The break screen has shortcuts for Phone, Messages and Home. The launcher, Aware, Android Settings, phone and default SMS app stay available. Add extra allowed apps here, for example BankID or Maps. Only launcher apps are subject to general breaks. The timer uses elapsed time during a boot and recovers an existing break from its saved wall time after reboot.
- Turn on **Quiet hours** for Instagram (including Lite) and Telegram (including the direct version and X) every night from 22:00 to 07:00 local time. Use the time buttons and weekdays to adjust it. Overnight windows belong to the day they start. Equal start and end times mean 24 hours. Review **Choose paused apps** for alternative clients. Quiet hours override extra exceptions and Mindful mode and work with breaks off.
- The early unlock counter counts live checks while a break is active. The gap report uses recorded phone sessions today and compares all gaps to the currently selected goal. It cannot determine why you picked up the phone.

### What Android allows

During an active break or quiet hours, the listener checks recent app resume events approximately every 600 ms while unlocked. At a boundary it also checks which app was already open. Outside these periods the listener waits for OS signals and rule boundaries. No app content, screenshots or keystrokes are inspected.

The full-screen overlay is a personal aid. It cannot suspend apps or prevent background activity. Apps may show briefly, play audio or show notifications. Web versions, other profiles, multi-window use, missed events, calls and protected screens can escape coverage. Settings remain accessible, so you can change the rules or stop the service. Changes take effect immediately. The local backup preserves usage history only. Set up Focus again after reinstalling.

## Reading the numbers

- Recorded phone use requires evidence of an interactive display and a hidden keyguard. A wake on the lock screen alone does not count. The dashboard itself counts toward unlocked screen time.
- Android reports app lifecycle events for the current Android user. App sessions measure foreground intervals during unlocked use. They cannot establish where your attention was, including while an overlay is visible. Split-screen app time may overlap. The phone total is calculated independently.
- Launches are inferred session starts, including returning to an app. A short same-app activity change can be merged. Unlocks use keyguard-hidden events and live USER_PRESENT signals, not biometric or PIN data. Counts and durations may differ from Digital Wellbeing. A package name and placeholder appear when an icon is unavailable.
- The initial import reads the detailed event history Android retains plus its available daily, weekly, monthly and yearly aggregates. The Android summaries screen displays those overlapping buckets separately. They do not reconstruct missing sessions or inflate recorded lifetime totals. Historical interactive time can include lock screens.
- Room stores UTC timestamps. Reports regroup the whole timeline in the current device time zone. Switching time zones can move activity to another date without changing elapsed time. The original time zone of old Android events is unavailable. Yesterday uses the same local wall time. Midnight clips sessions without adding another launch.
- Activity before the earliest usable event is unknown. A missing shutdown boundary can leave an incomplete session. Reboot and known coverage gaps prevent carrying that session indefinitely. Short unreported omissions are not always detectable. A backwards wall-clock change pauses import until the last recorded time is reached again.
- Lifetime percentages divide recorded duration by elapsed time from the first detailed event, including gaps. A daily average uses 24-hour equivalents with a one-day minimum. An app uses the same denominator as the phone. Partial history can understate actual use.
- The service reacts to screen-on, unlock and screen-off events. For up to 30 seconds after waking, it also rechecks whether the keyguard is gone. A later USER_PRESENT signal starts a fresh check. The report stays hidden while the phone is locked. A six-hour best-effort WorkManager job reconciles history. Doze and vendor restrictions can delay updates. Refresh on demand in the app.

## Files and privacy

Settings → Local files saves to the system Internal storage or Downloads provider. The Android cloud backup and transfer paths are disabled. Files are unencrypted. Store them privately and avoid synced folders. CSV and JSON include sessions, unlocks, gaps and separate imported summaries. Times use Unix milliseconds. CSV escapes spreadsheet formula prefixes.

A versioned gzip .aware file preserves the event journal, history, gaps and tracking dates. Restore validates the stream and merges records inside a transaction, then reconstructs sessions. Restore your own backup before starting tracking on a replacement phone. Avoid combining overlapping histories from different devices. System permissions and preferences must be set on each phone. There is no automatic expiration or destructive database migration. Back up before changing devices. Database and export size grow with history.

## Explore the source

- [Unlock listener](app/src/main/java/dev/honify/aware/Monitoring.kt) and [dashboard](app/src/main/java/dev/honify/aware/Dashboard.kt)
- [Session reconstruction](app/src/main/java/dev/honify/aware/Timeline.kt) and [reports](app/src/main/java/dev/honify/aware/Reports.kt)
- [Focus rules](app/src/main/java/dev/honify/aware/FocusRules.kt) and [app monitoring](app/src/main/java/dev/honify/aware/FocusWatch.kt)
- [Android tests](app/src/androidTest/java/dev/honify/aware/) and [GitHub Actions workflow](.github/workflows/android.yml)

## Build and verification

Use JDK 21, the checked-in Gradle wrapper, and Android SDK platform 37.2 with Build Tools 36.0.0 and 37.0.0. The build downloads dependencies. The installed app has no Internet permission.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
./gradlew connectedDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The second command requires an emulator or device. The GitHub workflow targets API 31, 34, 36 and 37.0 x86_64 emulators. On these isolated emulators only, the workflow enables the unlock integration test to verify overlay display on two ordinary wake cycles outside the app, two early checks, and scheduled coverage of an emulator app already open and relaunched. Its artifact job runs after verification. Real Samsung verification is still necessary. Test biometric and PIN unlocks, rapid relocks, calls, split screen, battery saver, reboot, revoking permissions, force-stop and re-opening, and backup round trips.
