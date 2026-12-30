# Enchiridion development notes

> Historical document. See [current project status](PROJECT-STATUS.md) for the latest build, test results and open work.

[Back to Enchiridion](../README.md) · [Current testing guide](TESTING.md)

> [!NOTE]
> This is an archive of the earlier project overview, including version-specific instructions. Use the current testing guide for Android build requirements and testing steps. Local files and services mentioned here are available only to people who set them up.

**0.99 Android release review** · [Builds, tests and remaining work for 1.0](PLAY-RELEASE-099.md) · [Full roadmap](ROADMAP-099.md) · [Local practitioner accounts](PRACTITIONER-HUB-092.md). The commercial preview excludes the fictional practice trials. Neither Android bundle is signed for release.

**0.90 Android rehearsal** · [Riley’s device checks and Squarespace results](PRACTITIONER-090.md). Owner and BackendQA build 58 support 60, 15 and 5 minutes of fictional Fern Wi-Fi access. The disabled Squarespace example remains at 0.85.

**Practitioner portal 0.85 · Fern Practice** · [Start Fern Wi-Fi](../Start-Fern-WiFi.cmd), open the local inbox at `http://127.0.0.1:49770/` on this computer and choose **Menu → Fern Practice** in Enchiridion Owner 0.85. [Riley’s eight weeks, ChatGPT and test evidence](PRACTITIONER-085.md) · [Local AUD $15 monthly simulation and goals](PRACTITIONER-080.md) · [Joint pilot and release review](PRACTITIONER-PILOT.md). Three fictional patients. No payments or commercial distribution. The [original USB rehearsal](PRACTITIONER-070.md) remains separate.

**Android 0.41 (49), development candidate** · [Automatic encrypted backups, code guide and verification](QA-ANDROID-041.md)

**iPhone 0.40 (40), source in progress** · [Appointment reports, test results and remaining device checks](QA-IPHONE-040.md)

**Android 0.39 (48), development build** · [Reminders and consent](QA-ANDROID-039.md) · [Multi-year checks](QA-ANDROID-038.md) · [Pilot and upgrade checks](QA-ANDROID-037.md) · [Onboarding and ChatGPT checks](QA-ANDROID-036.md) · [Privacy and recovery checks](QA-ANDROID-035.md) · [Two-phone recovery results](QA-ANDROID-034.md) · [Practitioner reports and backup guide](TESTER-GUIDE.md) · [Draft roadmap to 1.0](ROADMAP-V1.md)

Start with the [product vision](PRODUCT-VISION.md) for the priorities behind daily writing, honest whole-journal insights and graphs.

## January MVP target

The target for **1 January 2027** is a working Android and iPhone beta for invited testers, with direct ChatGPT connection. Prioritise the Android pilot while iPhone access is arranged. See the [delivery plan and acceptance gates](MVP-PLAN.md) and [device test results](QA-2026-12-17.md). No additional spending is approved.

`node --test tests/chatgpt-plan.test.mjs` checks the practitioner inbox’s ChatGPT protocol using synthetic identities and streams, without live inference. Android journal accounts remain separate. On macOS, `bash scripts/Check-iOS.sh` runs Foundation checks and an unsigned simulator build with Xcode/XcodeGen. The manual `.github/workflows/ios-checks.yml` can use included compute in the private repository only after verifying an account-wide $0 hard Actions budget and available allowance. A simulator build does not provide iPhone tester distribution.

## Whole-journal insights

On Android, **Insights** opens an offline overview. It counts daily entries from the first recorded day through the selected day or the end of the selected review period, capped at today. Choose a tracker or switch to **Last 7 days only**. Daily averages give each logged day equal weight. A dash means no log. Longer charts group dates and show the number of days logged in each group.

**Insights → All → Year by year** breaks the selected tracker down by calendar year. The first and last years can be partial. Recorded years are counted separately for each comparison. A higher or lower result describes the direction of the median difference within that year. Group boundaries can change each year. Explore a year for monthly bars, dated exceptions, milestone weeks and selected writing. Question previews start with one tracker’s figures for one year. The preceding recorded year’s figures and individually chosen free-writing dates are separate opt-ins. Milestone names and notes are excluded.

**Insights → Discoveries** uses the selected 7 days, 30 days or All, across enabled trackers. It compares sleep and same-date mood, exercise and next-day energy, and social contact (yes/no) and next-day mood. Both dates must be inside the window. Tap a finding for the graph, group medians, coverage, exceptions where present and matching dates. At least three pairs per group and a minimum difference are required. Exploratory patterns do not establish cause. **Around milestones** compares one week on each side inside the selection, excluding the event date.

**Preview AI interpretation** is optional. It shows the exact aggregate prompt for one qualifying comparison. This route excludes dates, individual readings, milestone details and journal text. Enable and connect in Menu → AI summaries to choose a model and explicitly send. The reply is saved under AI summaries. Other AI summary options have different scopes; read each preview.

**Menu → Ask My Journal** accepts your own question or a suggestion. The default is enabled trackers over the last 30 days through today. Choose 7 days, 30 days or all daily entries. Free writing, daily intentions, goals and prompt answers are opt-in under **Include daily writing**. This route does not include milestone fields or longer-period reviews. Custom habit names or details in free text may identify people. **Ask about this discovery** uses just the selected aggregate results and your question. **Preview question → Preview exact text** shows the request. If too large for a single request, narrow it; nothing is silently truncated or split.

**Try a fictional example** uses a fixed exercise and next-day energy comparison and ignores anything typed or logged. To test your connection, opt in and connect through **Menu → AI summaries** first, choose **Load ChatGPT models**, check the account and plan, then deliberately send. Credit settings apply. The reply is labelled fictional. Reopen saved replies in **Menu → AI summaries → View summary**. Questions and answers are saved locally with their scope, not a duplicate of the outgoing prompt. An **Ask a follow-up** starts with the preceding question and reply only, with no new entries selected. Check the scope for every send. Withdrawing AI consent removes local saved replies, not material already sent externally.

Android 0.31.1 displays common Markdown headings, bullet lists and emphasis in saved AI replies without changing stored text. Structured replies can expand evidence and exceptions; unrecognised section layouts remain readable as one reply.

With Sleep and Energy enabled, choose **Compare sleep & energy**. The comparison uses total sleep and average energy recorded on the same date, with no assumption about when a night began. It shows the two groups, their median energy, exceptions and the underlying dates. **Last 7 days only** also applies to comparisons.

With Exercise and Mood enabled, choose **Compare exercise & mood**. Each date contributes total exercise minutes and average mood out of five. An explicit zero counts. Days missing either log are excluded. The app highlights a difference when each group has at least three days and the medians differ by at least 15 minutes and half a mood point. These are descriptive cutoffs. The records alone cannot establish cause.

In this build, tap **AI summaries** in the overview to reach the ChatGPT options below. The ChatGPT whole-journal preview runs through today even if you were viewing an earlier day. The older 0.18 build opens those options directly.

Once connected, use **Insights → AI summaries → Send entire journal** on Android 0.19. The preview shows the range through today, recorded days, reviews and any extra ChatGPT requests needed for longer journals. Expand **Preview exact text** to inspect each part. This option includes free writing, goals, guided answers, supported habits and weekly through yearly reviews. Structured social contact names and food descriptions are excluded. Names and sensitive details may still appear in your writing.

Use **Insights → AI summaries → View latest summary** on Android 0.19 to reopen the newest reply. For a narrower selection use **Menu → AI summaries**. Its custom controls start with the last 30 days of habits.

## Share a summary with a healthcare professional

Open **Menu → AI summaries → View summary → Share summary** or open your latest reply from **Insights**. On iPhone use the share icon at the top of the saved reply. Edit out anything you want to keep private. **Cancel** discards your edits and leaves the original intact. **Choose app** opens the phone’s share sheet. Select a method agreed with your healthcare professional, check the recipient and review the message before sending.

The draft contains the selected reply, the saved date and the period covered when known. It omits the original prompt, separate journal entries, model and account details. The reply itself may repeat personal information or contain errors. Deleting the summary or withdrawing consent in Enchiridion cannot recall an external copy. The app does not automatically send anything to a clinician or maintain a contact list.

## Android private test

Each day starts with **Goals and intentions**, followed by **Quick log**, then **Daily reflection**. **Meal** and **Mood** come first within Quick log when enabled. Free writing and Prompts sit side by side in Daily reflection. Questions are optional. Switching views alone leaves a blank day empty. A day with only prompt answers reopens on **Prompts**. See the [tester guide](TESTER-GUIDE.md).

**Menu → Monthly** shows how many days contribute to each weekly bar. An exercise log of zero counts towards the average. A day with no exercise log is excluded.

If **Editing paused** appears, the entry or draft could not be read. You can retry the read or open another date. A failed save stays marked for retry when Android recreates the page. Keep that page open and tap the warning until **Saved on this phone** appears. If storage is unavailable, closing the app may lose unsaved changes.

The native Android app opens to today. The test application ID is `au.equinoxsolstice.enchiridion.privatebeta`. A fresh install starts with an empty journal. To preserve an existing test journal, update the same package using the same signing key. Never uninstall or clear the app to fix an update failure. Use Android 8.0 or later and synthetic entries during testing.

Version 0.11 hides open editors while the app is locked and restores unfinished input after a successful unlock. Dialog windows also block screen capture, matching the main journal window.

Version 0.13 adds a direct ChatGPT option in **Menu → AI summaries**. Enable AI summaries and choose **Connect ChatGPT**. Sign in through the browser and return to Enchiridion. Choose the data to include, tap **Generate insights**, then check the exact preview. **Load ChatGPT models** sends no entries. Select a model and tap **Send to ChatGPT** to share the preview with OpenAI using your plan and save the completed reply. Check your credit settings first. There is no API-key fallback. **Withdraw AI consent** deletes local replies and disconnects accounts. Manage provider-side data separately in ChatGPT Settings. Manual copying remains optional.

- Start with an intention and checkable daily goals. Unchecked goals follow you to the next day. Add and check off goals at the top of a weekly review, or plan next week’s goals at the bottom. Weekly and monthly goals can link to monthly intentions.
- In **Quick log**, tap **Meal** or **Snack**, enter a description and save. Reviews use the counts. Use **Menu → Trackers and targets** to set a water unit, choose which trackers appear and set optional targets. **Menu → Add a custom habit** adds a tracker with a unit of your choice.
- Quick log lists every enabled tracker and custom habit. Tap one to enter a log, or tap an existing record below the grid to edit it. Each guided reflection question has its own answer box.
- Open **Menu → Calendar** or tap the date on Daily. Choose a day in the grid, a numbered week under **Weekly reviews**, or the **Monthly**, **Quarterly** or **Yearly** button. A dot and a solid background mark recorded entries. A star replaces the dot on a day with a milestone; a longer review does not mark each day as filled. Tap the month heading to browse other months and years, or use **Jump to date** for a specific day. Opening an empty date leaves it empty.
- **Menu → Milestones → Add milestone** starts on the date you’re viewing. Tap the date to change it before saving. Give the event a title and optionally add a note. Multiple events can share a day. Tap a star-labelled event on Daily or a title in Milestones to open it. Scroll for **Edit milestone** and **Remove milestone**. Removing a milestone leaves your other writing and logs alone.
- **Before & after** compares 7 or 30 days on each side of an event, excluding the event date. Choose Sleep, Mood, Energy or Exercise. Each recorded day counts once. Zero counts; missing days do not. Partial ranges stop at today. Read the coverage before interpreting a difference: timing alone does not establish cause. Milestones are included in local Search and journal backups but excluded from AI summary inputs.
- **Menu → Search** finds a word or literal phrase on this phone, ignoring capitalisation. Tap **Find** to search free writing, prompt answers, intentions, goals, food descriptions and social contact names. Choose an entry type or use **Dates** to set either or both limits. A review is included if any part overlaps the range. Each entry appears once with a highlighted excerpt; tap it to open the original. Results are ordered by period start, newest first, with 20 per page. Unreadable entries are counted separately. Closing Search clears the search screen. No separate search index, search history or AI request is created.
- In **Menu**, choose Daily, Weekly, Monthly, Quarterly or Yearly. **Trends** compares days in a week, weeks in a month, months in a quarter and quarters in a year. Choose one recorded tracker at a time. Weeks run Monday to Sunday. The week containing 1 January is Week 1. Existing weekly review text is associated with the new week that overlaps six days of the old week. Daily records retain their original dates. In the monthly review, mark each weekly goal **Achieved** or **Not achieved**. A carried goal appears once. An achieved goal stops carrying into weeks that start after that month. Monthly reviews also show weekly excerpts, and yearly reviews show quarterly excerpts.
- Socialising is a daily yes/no check-in with an optional description of who you spent time with. Separate contacts or groups with commas so reviews can show repeated contacts. To delete a check-in, tap it under **Logged entries**, tap **Remove** and confirm. This clears the answer and contacts for that day.
- **Menu → Journal reminders** shows the day for each period and previews the next reminder. Choose one local time for the selected reminders. Android can deliver reminders later than the selected time. Tap a reminder to open the corresponding entry. **Menu → App tour** reopens the guided tour. The final step offers to change the water unit or add a custom habit.

Journal entries stay in the app’s private storage. ChatGPT is optional. Sending a review shares the selected records with OpenAI. Sharing a saved reply exports the edited copy only.

Use **Menu → Backup & recovery** for manual encrypted files. Checking a file shows which kinds of data are missing or differ on this phone, without displaying journal text. A match leaves everything alone. A conflict blocks restore. Keep the file and recovery key separate and retain the original phone until you have checked the restored journal after a restart. There is no automatic cloud recovery. Clearing app data or uninstalling removes entries. See the [two-phone recovery checks and remaining limits](QA-ANDROID-034.md).

## Build and test

Open the `android` folder in Android Studio. Use Android SDK Platform 35, Android Gradle Plugin 8.7.3, Gradle 8.9 and JDK 17, then build the debug variant. The debug APK is for the private group. Store distribution requires a release build with distribution signing.

On a test phone, enter a daily goal, close and reopen the app offline, then visit the next day and check the goal. Confirm it disappears from subsequent days. Log a meal, a snack and a custom water amount. Check the weekly and monthly values and verify that food descriptions are visible only in the daily log. Set a test reminder a few minutes ahead and open the entry from the notification. Repeat with Android notification permission disabled and re-enabled.

## iPhone 0.40 source checkpoint

**Menu → Prepare for appointment** builds an editable report offline. Enter the purpose and priorities, choose optional measurements and inspect the dated evidence. **Save draft** keeps an independent copy in **Menu → Report drafts**. Changes to your journal won’t alter that copy. **Choose app** hands the reviewed text to the iPhone share sheet. Check the text and recipient before sending. Draft names and dated evidence stay on the phone unless you type those details into the report.

With Swift installed on Linux or macOS, `bash scripts/Check-iOS.sh --models` runs the offline report, review and summary checks and parses the Swift sources. The [0.40 evidence log](QA-IPHONE-040.md) tracks recovery, privacy, build and physical testing still required before an iPhone pilot.

The iPhone source now includes **Menu → Weekly, Monthly, Quarterly and Yearly**. Reviews have saved intentions, checkable goals, separate reflection answers, chart values with missing-day coverage and links to the entries being reviewed. Unfinished daily goals carry forward; completing one records the result on that day and stops later rollover. Earlier free-text daily goals remain available. Sleep and Energy join the built-in trackers, Water supports mL, and Socialising offers Yes/No. Custom habits, targets and journal reminders remain Android-only.

Version 0.13 includes an experimental local ChatGPT connection, account selection, Keychain storage, token refresh and a model picker below the exact prompt. Physical-device sign-in and tester distribution remain unverified.

**Menu → AI summaries** is also available in the iOS source. It uses the iPhone’s existing daily journal and trackers. The iOS clipboard prompt stays on the device and expires after five minutes. Withdrawing consent deletes all replies saved in Enchiridion and clears a copied prompt if it is still on the clipboard from the current app session.

On a Mac with Xcode and XcodeGen, run `bash scripts/Generate-iOS.sh` to create the app icon asset catalog and project. Use `bash scripts/Check-iOS.sh --ui` to run the offline protocol, review and sharing checks, compile an unsigned device build, and test the journal on an iPhone simulator. Simulator UI tests use local signing for Keychain access. Device distribution still requires separate signing and approval.

### Local Android QA

Use `./scripts/Build-Android.ps1 -Tester` for a non-debuggable private tester build. It uses the same application ID and local development signing key as the owner's beta. Keep that key private and back it up securely for future updates. This package is for private testing only. The script checks its signature, package identity, debug flag and absence of test instrumentation.

For the sharing checks on a previously seeded offline sandbox, install the updated `-JournalQA` APK in place and run `adb shell am instrument -w -e phase verify-sharing au.equinoxsolstice.enchiridion.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks`. The test intercepts the Android chooser and inspects a synthetic outgoing text value locally. It does not select a recipient.

The offline sandbox has no launcher icon. After a successful sandbox run, install a rebuilt sandbox in place with `adb install -r build/android-journalqa/enchiridion-journalqa.apk` and run `adb shell am instrument -w -e phase verify-update au.equinoxsolstice.enchiridion.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks` to verify the existing synthetic entries without reseeding them.

On Windows, `./scripts/Build-Android.ps1` builds and verifies the debug APK directly with Android SDK Build Tools 35.0.0 and Android Studio's JDK. This fallback requires no Gradle download and reads the version from `android/app/build.gradle`. Override `-Sdk`, `-Jdk` or `-KeyStore` for other installations. It uses the existing Android debug key; do not commit the key or use a debug APK for store distribution.

`./scripts/Build-Android.ps1 -JournalQA` builds `au.equinoxsolstice.enchiridion.journalqa` without internet permission. Install the APK into a fresh test profile and run `adb shell am instrument -w au.equinoxsolstice.enchiridion.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks`. The suite requires empty sandbox storage. Look for `INSTRUMENTATION_CODE: -1` and a passing count. This suite passed 305 checks and UI actions on Android API 37, including a synthetic plan client and a real Keystore.

`./scripts/Build-Android.ps1 -QA` builds the separate `au.equinoxsolstice.enchiridion.qacheck` app. Open its **ChatGPT connection check** with `adb shell am start -n au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.ChatGptConnectionCheck`. It waits for manual sign-in, then offers account models and one fixed sample. It never reads journal storage. Credentials stay in memory for retry until success or cancellation triggers a revocation attempt. The 12 December live sample succeeded with `gpt-6.3-astra` and remote revocation was confirmed. The normal 0.13 journal APK has internet permission for optional ChatGPT access and omits all instrumentation.

The QA-only protocol suite runs with `adb shell am instrument -w au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.ConnectionProtocolChecks`. This requires no change to QA data. The previous 40 standalone checks and seven refresh cases also run in the journal sandbox.

The account vault passed 20 synthetic Keystore checks using `adb shell am instrument -w au.equinoxsolstice.enchiridion.qacheck/au.equinoxsolstice.enchiridion.dev.CredentialStoreChecks`. For process restart verification add `-e phase prepare` and then `-e phase verify` before the component name on two separate runs. This exercise uses a dedicated synthetic vault and key.

Build the older web companion with `node build.mjs`, then verify it with `node --test tests/model.test.cjs tests/api.test.mjs` and `node tests/browser.mjs`. See [QA findings](QA-2026-12-10.md) and [ChatGPT integration decisions](CHATGPT-INTEGRATION.md).
