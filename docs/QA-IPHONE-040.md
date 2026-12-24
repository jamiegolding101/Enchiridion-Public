# iPhone 0.40 evidence log

23 December 2026 · Development source 0.40 (40) · Android baseline 6d31ef5

The iOS project moved from 0.15 (15) to 0.40 (40) for the first appointment report changes. The milestone remains open. No Xcode build, simulator run, physical iPhone or TestFlight result has been recorded for 0.40.

| Journey | Current source | Evidence needed on physical devices |
| --- | --- | --- |
| First day | Daily writing and food and mood logs in Journal.swift. The simulator test now checks all three after relaunch. | New tester records a fictional meal, mood and sentence offline without coaching, reopens all three and finds a pattern. |
| Recovery | JournalStore writes a protected local draft before the main file and offers retry. No portable recovery flow found. | Verify a file in Files, then independently restore with password and recovery key on a second phone. Compare dates, drafts, settings and summaries. Interrupt a write and simulate full storage. |
| Privacy | Inactive scene covers and protected files exist. Independent PIN, biometric fallback and configurable lock controls remain open. | Interrupt editing, inspect the app switcher, cancel authentication, unlock and verify that writing survived. Check reauthentication before export. |
| Reports | Separate appointment reports and saved drafts now have offline model coverage. The simulator scenario is ready to run. | Verify the form, review, independent edits, deletion, share cancellation and inactive screens using the steps below. |
| ChatGPT | Preview, sign-in, archive and withdrawal flows exist. Automated provider tests use fixtures. | Cancel a preview, check quota failure without automatic retry, deliberately send a fictional example and reopen exactly one new reply. |
| Upgrade | Separate seed and reopen UI tests exist. | Update the same signed installation in place and compare the fictional records, consent and saved replies. |

## Review and consent changes alongside Android 0.95

The appointment and saved-summary screens now share the same review controls. These changes have syntax and source checks only. Keep the original offline results below separate from this implementation.

1. Open a fictional report. Edit out a sentence and tap **Show on this phone**. Verify that only the remaining text is visible. End review and confirm that the edited copy remains available.
2. Choose **Share PDF**. Check that blank, short and mismatched passwords keep **Protect PDF** disabled. Use a new fictional 12–32 character password and tick consent. Verify that **Choose recipient** appears only after protection succeeds. Discard and repeat from a saved summary.
3. Background the app while reading, then return. Verify the inactive cover and confirm that the approval switch is off. Cancel the system chooser and verify the original report or summary is unchanged.
4. Open a fictional PDF in an independent reader. Check that it requires the correct password, all pages are present and the final line is readable. Verify cancellation, backgrounding and a failed transfer. Production parity requires device evidence.
5. The simulator test scheme includes **ReportTests** for invalid input and a long protected PDF. Run the existing Check-iOS.sh --ui workflow on a Mac. Syntax parsing cannot verify the Apple PDF framework or recipient handoff.

## Offline results

Swift 6.1.2 on Debian arm64 ran `bash scripts/Check-iOS.sh --models` with fictional entries. The 55 appointment checks in [ios-reports.swift](../tests/ios-reports.swift) passed, including a second compilation in Swift 5 language mode with warnings treated as errors. They cover the following behaviours.

- A 366-day leap year includes 29 February. A shorter comparison crosses Sydney’s daylight saving change. Each logged day contributes once. A logged zero and an unlogged day remain distinct. A missing baseline suppresses the difference.
- An unreadable pending daily draft takes precedence over older readings and is flagged. The generated copy excludes food descriptions, private writing, unselected trackers and the dated evidence list.
- GP and psychologist copies for the same year remain independent. An injected out-of-space error preserves earlier copies. Stale edits and deletions are rejected. A mismatched file ID leaves other drafts readable. A whole-journal AI preview excludes report drafts.

The existing 51 review checks and the summary selection, sharing and draft tests passed. All 13 Swift app files are listed in the project. The app and UI test sources passed syntax parsing. SwiftUI type checking, the iOS file protection and backup exclusion flags, real disk failures and share sheet behaviour still need Apple hardware or tooling. The four offline export tests and 21 Node tests also passed.

## Appointment walkthrough for iPhone

1. Use a disposable test journal. Log fictional meals, mood and writing, then open **Menu → Prepare for appointment** with the phone offline. Enter a GP, purpose and priorities. Leave measurements off and review the agenda. Cancel to check the form is intact.
2. Select Mood and Meals. Compare an equal period or use **Use previous visit**. Review the dates, coverage and missing baseline. **Preview dated evidence** should show only the selected readings and any unreadable dates. Inspect the report for private details and remove a line.
3. Tap **Save draft**. Create a separate psychologist copy for the same dates. Relaunch, open **Menu → Report drafts**, edit one and cancel an edit to the other. Check both after another relaunch. Swipe left on one, cancel deletion, then delete it and check the remaining copy.
4. In a fictional draft, give the local copy a distinct name and replace the report body with a short test sentence. Choose **Share PDF**, enter and confirm a fictional password, enable consent, tap **Protect PDF**, then **Choose recipient**. Inspect the preview and cancel without selecting a recipient. Verify the draft name, removed lines and dated evidence stayed out of the shared text. Inspect the app switcher from the form, editor and evidence list. Repeat with enlarged text.

The simulator test `testAppointmentDraftsStaySeparate` covers creation, relaunch, editing and cancellation without selecting a share destination. Only the manual check opens the system share sheet. Drafts currently stay on this iPhone. Replacement-phone recovery remains open.

## Run order

1. On a Mac with Xcode and XcodeGen, run `bash scripts/Check-iOS.sh --ui` with a disposable simulator. Run the separate upgrade check with the baseline checkout specified in the iOS workflow.
2. Close the open recovery, privacy and report gaps before an invited pilot. Keep external AI use separate until access is confirmed.
3. For each physical run record build, device model, OS, journey, expected and actual outcome, defect and retest. Exclude names, journal text, authentication details and recovery keys.

The [roadmap](ROADMAP-V1.md) requires physical iPhone evidence and an invited pilot before closing 0.40.

## Optional iPhone app lock

The lock uses [Apple device authentication](https://developer.apple.com/documentation/localauthentication/lapolicy/deviceownerauthentication). It relies on device security credentials. A person who knows the device passcode may also open the journal. No independent journal PIN is implemented on iPhone.

Use a disposable device with fictional content. Keep credentials out of test notes.

1. Start with app lock off. Open Menu and App lock. Cancel activation, check that the setting remains off, then enable it using device authentication.
2. Choose Lock now. Cancel an unlock and confirm the journal stays hidden. Try the device passcode fallback. Test with Face ID or Touch ID if available.
3. Leave a report sheet open with unsaved edits. Send the app to the background, inspect the app switcher and reopen it. Check that the entire sheet remains hidden until authentication, and that the edits survive.
4. Repeat from the consent sheet, calendar and an edited daily entry. Check hardware keyboard input, accessibility focus, external sign-in return and multiple iPad windows for unintended access.
5. Relaunch after termination. Verify the lock persists and that cancelling a request to turn it off keeps protection enabled. Test unavailable device authentication only with synthetic data.

These are acceptance steps. Apple runtime results are still outstanding.
