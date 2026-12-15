<h1 align="center">
  <img src="docs/aware.svg" width="68" alt=""><br>
  Aware
</h1>

<p align="center">
  <strong>What are you opening your phone for right now?</strong><br>
  See your screen time, unlocks and top apps the moment you unlock your phone.
</p>

<p align="center">
  <a href="https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml"><img src="https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml/badge.svg?branch=main" alt="Aware APK build status on main"></a>
  <a href="app/build.gradle"><img src="https://img.shields.io/badge/Android-12%2B-90E5CB?labelColor=172028" alt="Android 12 and newer"></a>
  <a href="#build-from-source"><img src="https://img.shields.io/badge/Kotlin-Jetpack_Compose-C8B9EF?labelColor=172028" alt="Kotlin and Jetpack Compose"></a>
  <a href="#privacy-and-backups"><img src="https://img.shields.io/badge/Privacy-Offline-F4C190?labelColor=172028" alt="Works offline"></a>
</p>

<p align="center">
  <a href="#get-the-apk"><strong>Get the APK</strong></a> ·
  <a href="https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml">Build status</a> ·
  <a href="#first-unlock">Setup</a> ·
  <a href="#focus">Focus</a> ·
  <a href="#build-from-source">Build from source</a> ·
  <a href="https://www.swedq.se/blog/what-comes-after-saas-ai-built-personal-software">Blog post</a> ·
  <a href="https://github.com/honify/screen-time-awareness-app/issues">Issues</a>
</p>

<p align="center">
  <a href="docs/screenshots/daily-report.webp"><img src="docs/screenshots/daily-report.webp" width="18%" alt="Daily report with unlocked time, 27 unlocks and an hourly chart"></a>
  <a href="docs/screenshots/lifetime.webp"><img src="docs/screenshots/lifetime.webp" width="18%" alt="Lifetime report showing recorded hours as complete days"></a>
  <a href="docs/screenshots/focus.webp"><img src="docs/screenshots/focus.webp" width="18%" alt="Mindful mode with a 15-minute break between sessions"></a>
  <a href="docs/screenshots/quiet-hours.webp"><img src="docs/screenshots/quiet-hours.webp" width="18%" alt="Quiet hours for Instagram and Telegram from 22:00 to 07:00"></a>
  <a href="docs/screenshots/settings.webp"><img src="docs/screenshots/settings.webp" width="18%" alt="Settings with usage access, overlay permission and the Test popup button"></a>
</p>
<p align="center"><sub>Daily report · Lifetime · Focus · Quiet hours · Settings &nbsp; / &nbsp; Select a screenshot to enlarge it.</sub></p>

The first screenshot shows **1 hour 16 minutes** of screen time. It also shows **27 unlocks**. If you want to check your phone less often, that second number might be the one you care about.

Aware shows both numbers before you open another app. Tap **Continue** to get on with your day, or set a break between visits. Everything runs on your phone, without an account, analytics or an Internet connection.

## Get the APK

1. Sign in to GitHub and open [Aware APK in GitHub Actions](https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml).
2. Open the newest run on `main` with a green check mark. Under **Artifacts**, select **Aware-APK**.
3. Extract the ZIP and open **Aware.apk** on your Android 12+ phone. The archive also contains a SHA-256 checksum and a list of permissions.

GitHub keeps these downloads for up to 30 days. If the artifact has expired, you can [build the app locally](#build-from-source).

> [!IMPORTANT]
> **Back up your history before switching builds.** GitHub runners use temporary debug signing keys. Android can reject an update signed with a different key. Uninstalling Aware deletes its local history. Use **Settings → Local files → Save backup** first.

<details>
<summary>Install with ADB or check the download</summary>

From the extracted folder, run `sha256sum -c SHA256SUMS` on Linux or `shasum -a 256 -c SHA256SUMS` on macOS. Review `permissions.txt` before granting special access.

With Android Platform Tools installed, enable USB debugging, connect your phone and accept the device prompt. Run these commands from the same folder.

```sh
adb devices
adb install -r Aware.apk
```

Disable USB debugging afterwards. If you see `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, check the signing key. For repeat installs, build on the same computer and keep the same local signing key.

</details>

## First unlock

1. Tap **Open usage access** and select **Aware**. The first import reads the history Android still has.
2. Tap **Allow on top** for the unlock dashboard. Enable notifications to see when the listener is running.
3. Tap **Enable dashboard**, lock your phone and unlock it. To preview the dashboard without counting another unlock, use **Settings → Test popup**.

Prefer to check your numbers on demand? Choose **Use reports only** after step 1. This turns off the dashboard and Focus.

<details>
<summary>What if the dashboard doesn’t appear?</summary>

Check **Settings → Diagnostics** for listener status, last sync and tracking gaps. Reopen Aware after a force-stop and restore any missing permissions. Android may restrict special access for sideloaded apps. Check the source and signature before granting access.

On Samsung Galaxy phones, check **App info → Battery → Unrestricted** and add Aware to **Battery → Background usage limits → Never auto sleeping apps**. Menu names vary by One UI version.

The dashboard stays hidden while the phone is locked. Calls, protected screens and Android battery restrictions can suppress it. After a reboot, the listener may resume only after the first unlock.

</details>

## Focus

Enable the dashboard to use Focus. Breaks and quiet hours are optional. You can turn on either one or use both together.

| Goal | Try this | What happens |
| --- | --- | --- |
| Check less often | **Mindful** · 15 minutes | Turning the screen off starts a break. Unlock early and you can end it after a 10-second pause. |
| Keep the full break | **Strict** · 30 minutes | Early checks show the time left. There’s no skip button, and checking again won’t restart the timer. |
| End a long session | **Maximum session** · 20 minutes in either mode | A break starts when you reach the limit, even with the screen still on. |
| Leave social apps until morning | **Quiet hours** · 22:00–07:00 | Aware covers Instagram and Telegram during the selected hours. Choose your own apps and weekdays. |

**Phone and Messages stay available.** You can also reach Home, Android Settings and Aware. Use **Extra allowed apps** to keep essentials such as Maps available during breaks.

<details>
<summary>Timing, exceptions and Android limitations</summary>

Swipe to choose intervals from 5 to 120 minutes. The timer uses elapsed time until reboot, then recovers an active break from the saved clock time. The early unlock counter includes calls and messages during a break. The gap report compares recorded gaps today with your current goal.

Quiet hours follow local time. An overnight schedule belongs to the day it starts. Equal start and end times cover a full day. **Choose paused apps** lets you review alternative clients. The defaults include Instagram Lite, Telegram’s direct version and Telegram X. Quiet hours override extra exceptions and Mindful mode, even when breaks are off.

Focus uses an overlay. It cannot suspend apps or stop audio, notifications or background tasks. Only launcher apps are subject to general breaks. During a break or quiet hours, Aware checks recent app resume events about every 600 ms while unlocked. At a rule boundary it also checks the app already in use. Outside these periods it waits for Android events and the next rule boundary.

Apps can appear briefly. Other profiles, web versions, split screen, calls, protected screens and missed events can limit coverage. You can always change the rules or stop the service in Settings.

</details>

## Reading your reports

**Today** compares your usage with yesterday at the same local time. **Reports** breaks it down by hour and app. **Lifetime** converts the recorded total into whole days. Its start date can predate installation because Android may still have earlier usage events.

<details>
<summary>How Aware counts time, unlocks and launches</summary>

- Recorded phone use requires evidence of an interactive display and a hidden keyguard. A wake on the lock screen alone does not count. The dashboard itself counts toward unlocked screen time.
- Android reports app lifecycle events for the current Android user. App sessions measure foreground intervals during unlocked use. They cannot establish where your attention was, including while an overlay is visible. Split-screen app time may overlap. The phone total is calculated independently.
- Launches are inferred session starts, including returning to an app. A short same-app activity change can be merged. Unlocks use keyguard-hidden events and live USER_PRESENT signals, not biometric or PIN data. Counts and durations may differ from Digital Wellbeing. A package name and placeholder appear when an icon is unavailable.
- The initial import reads the detailed event history Android retains plus its available daily, weekly, monthly and yearly aggregates. The Android summaries screen displays those overlapping buckets separately. They do not reconstruct missing sessions or inflate recorded lifetime totals. Historical interactive time can include lock screens.
- Room stores UTC timestamps. Reports regroup the whole timeline in the current device time zone. Switching time zones can move activity to another date without changing elapsed time. The original time zone of old Android events is unavailable. Yesterday uses the same local wall time. Midnight clips sessions without adding another launch.
- Activity before the earliest usable event is unknown. A missing shutdown boundary can leave an incomplete session. Reboot and known coverage gaps prevent carrying that session indefinitely. Short unreported omissions are not always detectable. A backwards wall-clock change pauses import until the last recorded time is reached again.
- Lifetime percentages divide recorded duration by elapsed time from the first detailed event, including gaps. A daily average uses 24-hour equivalents with a one-day minimum. An app uses the same denominator as the phone. Partial history can understate actual use.
- The service reacts to screen-on, unlock and screen-off events. For up to 30 seconds after waking, it also rechecks whether the keyguard is gone. A later USER_PRESENT signal starts a fresh check. The report stays hidden while the phone is locked. A six-hour best-effort WorkManager job reconciles history. Doze and vendor restrictions can delay updates. Refresh on demand in the app.

</details>

## Privacy and backups

Aware stores usage history in a local Room database. It reads Android usage events without inspecting app content, screenshots or keystrokes. It uses no accessibility service. The [manifest](app/src/main/AndroidManifest.xml) disables Android cloud backup and removes Internet access. The build checks the packaged APK for Internet permission.

Under **Settings → Local files**, choose the format for your goal.

| File | Use it for |
| --- | --- |
| `.aware` | Restore your journal, history, gaps and tracking dates on another phone. Set up permissions and Focus again after restoring. |
| CSV or JSON | Analyse sessions, unlocks, gaps and imported Android summaries. Timestamps use Unix milliseconds. |

**Exports are unencrypted.** Save them privately in Internal storage or Downloads, away from synced folders. Never attach a usage export to a public issue.

<details>
<summary>Moving to another phone</summary>

Choose **Restore backup** before starting tracking on the new phone. Aware validates the compressed backup, merges records in one transaction and reconstructs sessions. Restore only your own backups and avoid combining overlapping histories from different devices. History has no automatic expiry, so the database and exports grow over time. CSV exports escape spreadsheet formula prefixes.

</details>

## Build from source

Use **JDK 21**, Android SDK platform **37.2** and Build Tools **36.0.0** and **37.0.0**. The included Gradle wrapper downloads dependencies. The application ID is `dev.honify.aware`.

```sh
git clone https://github.com/honify/screen-time-awareness-app.git
cd screen-time-awareness-app
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

With a device or emulator connected, run the Android tests and install the debug build.

```sh
./gradlew connectedDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The [GitHub Actions workflow](.github/workflows/android.yml) runs Android tests on API **31, 34, 36 and 37.0**. It also runs JVM tests and lint. Once verification passes, it builds the APK, verifies its signature, checks permissions and publishes the checksum.

<details>
<summary>What the emulator tests cover</summary>

On isolated emulators, the workflow enables an unlock test covering two wake cycles outside Aware, two early checks and a scheduled pause for an app that is already open and then relaunched.

On a physical phone, also test biometric and PIN unlocks, rapid relocks, calls, split screen, battery saver, reboot, permission changes, force-stop and reopening, and backup round trips.

</details>

### Explore the code

| Follow a feature | Start here |
| --- | --- |
| From unlock to dashboard | [Listener](app/src/main/java/dev/honify/aware/Monitoring.kt) → [Compose dashboard](app/src/main/java/dev/honify/aware/Dashboard.kt) |
| From Android events to reports | [Collector](app/src/main/java/dev/honify/aware/Collector.kt) → [Timeline](app/src/main/java/dev/honify/aware/Timeline.kt) → [Reports](app/src/main/java/dev/honify/aware/Reports.kt) |
| From break settings to an overlay | [Focus rules](app/src/main/java/dev/honify/aware/FocusRules.kt) → [App monitoring](app/src/main/java/dev/honify/aware/FocusWatch.kt) |
| Storage and exports | [Room database](app/src/main/java/dev/honify/aware/Store.kt) · [Backup and restore](app/src/main/java/dev/honify/aware/Transfer.kt) |
| Verification | [Unit tests](app/src/test/java/dev/honify/aware/) · [Device tests](app/src/androidTest/java/dev/honify/aware/) · [Build history](https://github.com/honify/screen-time-awareness-app/actions/workflows/android.yml) |

## Behind Aware

<a href="https://www.swedq.se/"><img align="right" src="docs/swedq.png" width="148" alt="SwedQ"></a>

I’m [Mehrdad Kianian](https://github.com/honify), a consultant at [SwedQ](https://www.swedq.se/). I built Aware as a personal project because I kept picking up my phone every few minutes. I wanted to see that habit at the moment I unlocked it.

I used Codex on my phone to create the first version and GitHub Actions to build the APK. That got me wondering how many of us would build our own apps if we could describe exactly what we needed.

Read my article on the SwedQ blog → [**What Comes After SaaS? AI-Built Personal Software**](https://www.swedq.se/blog/what-comes-after-saas-ai-built-personal-software)
