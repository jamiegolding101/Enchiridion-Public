# iPhone 0.40 evidence log

23 December 2026 · Source review only · Baseline 6d31ef5

The iOS project still declares 0.15 (15). No physical iPhone or simulator result has been recorded for 0.40. Keep Android results separate.

| Journey | Current source | Evidence needed on physical devices |
| --- | --- | --- |
| First day | Daily writing and food and mood logs in Journal.swift. The simulator test now checks all three after relaunch. | New tester records a fictional meal, mood and sentence offline without coaching, reopens all three and finds a pattern. |
| Recovery | JournalStore writes a protected local draft before the main file and offers retry. No portable recovery flow found. | Verify a file in Files, then independently restore with password and recovery key on a second phone. Compare dates, drafts, settings and summaries. Interrupt a write and simulate full storage. |
| Privacy | Inactive scene covers and protected files exist. Independent PIN, biometric fallback and configurable lock controls remain open. | Interrupt editing, inspect the app switcher, cancel authentication, unlock and verify that writing survived. Check reauthentication before export. |
| Reports | An editable AI summary copy exists. No independent appointment report drafts found. | Create separate GP and psychologist drafts. Edit one and check the other, exclude private writing and cancel sharing. |
| ChatGPT | Preview, sign-in, archive and withdrawal flows exist. Automated provider tests use fixtures. | Cancel a preview, check quota failure without automatic retry, deliberately send a fictional example and reopen exactly one new reply. |
| Upgrade | Separate seed and reopen UI tests exist. | Update the same signed installation in place and compare the fictional records, consent and saved replies. |

## Run order

1. On a Mac with Xcode and XcodeGen, run `bash scripts/Check-iOS.sh --ui` with a disposable simulator. Run the separate upgrade check with the baseline checkout specified in the iOS workflow.
2. Close the open recovery, privacy and report gaps before an invited pilot. Keep external AI use separate until access is confirmed.
3. For each physical run record build, device model, OS, journey, expected and actual outcome, defect and retest. Exclude names, journal text, authentication details and recovery keys.

The [roadmap](ROADMAP-V1.md) requires physical iPhone evidence and an invited pilot before closing 0.40.
