# Enchiridion mobile

Private development by Equinox and Solstice Health and Wellness.

## January MVP target

The target is **1 January 2027: Android and iPhone for invited testers, with direct ChatGPT connection**. Additional spending is unavailable before 25 December. See the [delivery plan and acceptance gates](docs/MVP-PLAN.md). The current 0.12 apps still use the manual ChatGPT handoff described below; direct mobile connection is unfinished.

`node --test tests/chatgpt-plan.test.mjs` checks the direct-account protocol spike using synthetic identities and streams, without sign-in or live inference. It is not connected to the apps. On macOS, `bash scripts/Check-iOS.sh` runs Foundation checks and an unsigned simulator build with Xcode/XcodeGen. The manual `.github/workflows/ios-checks.yml` can use included compute in the private repository only after verifying an account-wide $0 hard Actions budget and available allowance. A simulator build does not provide iPhone tester distribution.

## Android 0.12 private test

The native Android app opens to today. The test application ID is `au.equinoxsolstice.enchiridion.privatebeta`. A fresh install starts with an empty journal. Install over a previous 0.5–0.11 private test build to keep existing entries. Use Android 8.0 or later and synthetic entries during testing.

Version 0.11 hides open editors while the app is locked and restores unfinished input after a successful unlock. Dialog windows also block screen capture, matching the main journal window.

Version 0.12 adds **Menu → AI summaries**. Enable the pilot, choose what to include, and tap **Generate insights**. Review the prompt before copying it and opening ChatGPT. Paste and send it using your ChatGPT account. To keep a copy of the response on your phone, return to **AI summaries → Add ChatGPT reply**. **Withdraw AI consent** deletes saved summaries in Enchiridion. Manage any conversations you started in ChatGPT separately there.

- Start with an intention and checkable daily goals. Unchecked goals follow you to the next day. Add and check off goals at the top of a weekly review, or plan next week’s goals at the bottom. Weekly and monthly goals can link to monthly intentions.
- In **Quick log**, tap **Meal** or **Snack**, enter a description and save. Reviews use the counts. Use **Menu → Trackers and targets** to set a water unit, choose which trackers appear and set optional targets. **Menu → Add a custom habit** adds a tracker with a unit of your choice.
- Quick log lists every enabled tracker and custom habit. Tap one to enter a log, or tap an existing record below the grid to edit it. Each guided reflection question has its own answer box.
- Open **Menu** and choose Daily, Weekly, Monthly, Quarterly or Yearly in the sidebar. Choose **Calendar** at the top of the same menu to browse a month and open a day. A dot marks a saved daily entry. Opening an empty day leaves it empty. Weekly reviews compare days and monthly reviews compare weeks. Scroll through the enabled trackers’ charts. Weeks run Monday to Sunday. The week containing 1 January is Week 1. Existing weekly review text is associated with the new week that overlaps six days of the old week. Daily records retain their original dates. In the monthly review, mark each weekly goal **Achieved** or **Not achieved**. A carried goal appears once. An achieved goal stops carrying into weeks that start after that month. Monthly reviews also show weekly excerpts, and yearly reviews show quarterly excerpts.
- Socialising is a daily yes/no check-in with an optional description of who you spent time with. Separate contacts or groups with commas so reviews can show repeated contacts. To delete a check-in, tap it under **Logged entries**, tap **Remove** and confirm. This clears the answer and contacts for that day.
- **Menu → Journal reminders** shows the day for each period and previews the next reminder. Choose one local time for the selected reminders. Android can deliver reminders later than the selected time. Tap a reminder to open the corresponding entry. **Menu → App tour** reopens the guided tour. The final step offers to change the water unit or add a custom habit.

Journal entries stay in the app’s private storage. There is no account, cloud recovery, or export. Clearing app data or uninstalling removes entries.

## Build and test

Open the `android` folder in Android Studio. Use Android SDK Platform 35, Android Gradle Plugin 8.7.3, Gradle 8.9 and JDK 17, then build the debug variant. The debug APK is for the private group. Store distribution requires a release build with distribution signing.

On a test phone, enter a daily goal, close and reopen the app offline, then visit the next day and check the goal. Confirm it disappears from subsequent days. Log a meal, a snack and a custom water amount. Check the weekly and monthly values and verify that food descriptions are visible only in the daily log. Set a test reminder a few minutes ahead and open the entry from the notification. Repeat with Android notification permission disabled and re-enabled.

## iOS 0.13 source checkpoint

The iPhone source now includes **Menu → Weekly, Monthly, Quarterly and Yearly**. Reviews have saved intentions, checkable goals, separate reflection answers, chart values with missing-day coverage and links to the entries being reviewed. Unfinished daily goals carry forward; completing one records the result on that day and stops later rollover. Earlier free-text daily goals remain available. Sleep and Energy join the built-in trackers, Water supports mL, and Socialising offers Yes/No. Custom habits, targets and journal reminders remain Android-only.

The source passed Xcode simulator compilation, prompt checks and 51 Foundation checks on 12 December. The complete simulator UI flow, physical-device installation and distribution remain unverified. It still uses the manual AI handoff; direct ChatGPT connection remains unfinished.

**Menu → AI summaries** is also available in the iOS source. It uses the iPhone’s existing daily journal and trackers. The iOS clipboard prompt stays on the device and expires after five minutes. Withdrawing consent deletes all replies saved in Enchiridion and clears a copied prompt if it is still on the clipboard from the current app session.

On a Mac with Xcode and XcodeGen, generate the project using `xcodegen generate --spec ios/project.yml`. Build the Enchiridion scheme for an iOS 16 or later simulator. No physical iPhone is needed for that check. Run the Foundation tests with `swiftc ios/JournalModels.swift ios/AiSummarySource.swift tests/ios-ai-summaries.swift -o /tmp/enchiridion-ios-checks` followed by `/tmp/enchiridion-ios-checks`. In the simulator, verify consent, preview, copy, save, and withdrawal with synthetic entries.

### Local Android QA

On Windows, `./scripts/Build-Android.ps1` builds and verifies the debug APK directly with Android SDK Build Tools 35.0.0 and Android Studio's JDK. This fallback requires no Gradle download and reads the version from `android/app/build.gradle`. Override `-Sdk`, `-Jdk` or `-KeyStore` for other installations. It uses the existing Android debug key; do not commit the key or use a debug APK for store distribution.

`./scripts/Build-Android.ps1 -QA` builds a separate `au.equinoxsolstice.enchiridion.qacheck` app containing the synthetic instrumentation suite. Install that APK on an Android 10+ test device and run `adb shell am instrument -w au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.LiveChecks`. The suite requires that QA package to have empty data. It never accesses the private-beta journal. Check for `INSTRUMENTATION_CODE: -1` and a passing check count; ADB can return shell exit code zero for failed instrumentation.

The QA build also has a separate native **ChatGPT connection check**, opened with `adb shell am start -n au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.ChatGptConnectionCheck`. It waits for the user to start sign-in, then offers account models and one fixed sample message. It never reads the journal, keeps tokens in memory and attempts session revocation after success or cancellation. A failed sample retains credentials only in memory for retry. A browser return link contains no credentials. On 12 December the Android live sample succeeded with `gpt-6.3-astra`, and remote revocation was confirmed. This proves the QA route; the journal's production AI connection remains unfinished. The normal journal APK does not expose this activity or gain internet permission from the QA build.

Run only the offline protocol checks with `adb shell am instrument -w au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.ConnectionProtocolChecks`. This passed 40 cases and does not require empty QA data. Do not clear the QA app merely to rerun this check; its real account registration metadata should be retained.

The Android credential vault foundation passed 20 synthetic Keystore checks using `adb shell am instrument -w au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.CredentialStoreChecks`. To check persistence across separate instrumentation processes, run the same command with `-e phase prepare`, followed by `-e phase verify` before the component name. These checks use and remove only a dedicated synthetic vault and key. They do not access the real connection-check registration or journal. The vault is not yet connected to the journal UI or token refresh.

Build the older web companion with `node build.mjs`, then verify it with `node --test tests/model.test.cjs tests/api.test.mjs` and `node tests/browser.mjs`. See [QA findings](docs/QA-2026-12-10.md) and [ChatGPT integration decisions](docs/CHATGPT-INTEGRATION.md).
