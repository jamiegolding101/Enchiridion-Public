# Android 0.37 (46) pilot and upgrade evidence

23 December 2026 · Private development

**Passed for private main.** The owner chose the first-run rehearsal and the two-phone engineering checks as the merge criteria. No tester invitation or public distribution occurred.

| Check | A069 · Android 17 | T450H · Android 15 |
| --- | --- | --- |
| Fresh offline first day, restart and pattern evidence | Passed | Passed |
| 0.36 to 0.37 sandbox and owner in-place upgrades | Passed | Passed |
| Previous live reply and account retained | Passed after unlock | Passed |
| New fictional ChatGPT request and fresh-process reopen | Passed | Passed |
| Consent withdrawal, access, layout and reports | Passed | Passed |

## Scope

Use the [offline trial card](OFFLINE-PILOT.md) for a first-time participant. The owner rehearsal uses a separate installation and fictional entries. Independent installation and an uncoached trial by an invited tester remain open. The owner’s live connection does not establish permission to distribute ChatGPT access. See [integration decisions](CHATGPT-INTEGRATION.md).

## Changes and findings

The fourth tour step highlighted Menu while asking people to find patterns. It now targets Insights and explains why one day cannot provide a comparison. Help includes the installed version. The offline pilot omits the ChatGPT menus, comparison actions, browser callback, internet permission and test runner. Android sharing and user-directed backup file export remain available. No feedback collection service was added.

## Owner rehearsal and device checks

The owner used the isolated, non-debuggable offline trial on the A069 after installation by ADB. With only a task description, they reported that the meal, mood and writing survived reopening and that they found patterns. No new participant took part and independent installation remains untested.

Both devices passed the fresh offline instrumentation journey, including meal, mood and writing (23 checks and actions), restart (16), discovery evidence and the shorter range (33), then a second restart (16). The offline controls did not offer a connection or a send. A separate upgrade of each 0.36 sandbox preserved Android’s original installation time and all four checked preference files byte for byte. Both journals reopened with their original synthetic meal, mood and writing. The owner APK also retained its install time on both devices.

The A069 owner archive run initially stopped before it could verify the reply. Android reported a locked keyguard. The runner now checks for this condition before launching the owner test. It never unlocks the phone. After the owner unlocked the A069, the reply reopened. Both owner installs matched the 0.37 APK hash, reopened their previously saved fictional reply and retained their signed-in connection. Loading the live model catalog passed on each.

Each owner app cancelled a fictional preview without saving, verified the live model list and waited for a deliberate send. After one send per phone the archive grew by exactly one nonempty fictional reply without an outgoing prompt field. A fresh process opened the newest reply with its fictional label. No new sign-in was necessary.

On each upgraded offline sandbox, the quota and consent phase (93 checks and actions) verified cancellation, deliberate retry, late response handling, cancelled withdrawal, confirmed withdrawal and local credential removal with synthetic accounts. Subsequent runs covered connection recovery (72), layout (15), manual lock (22) and appointment preparation (83). Fresh-process checks (14 each) confirmed the journal persisted with consent off and no active account after withdrawal and again after the remaining checks.

All 21 Node tests and 15 Java suites passed. The packaging script verified the signature, offline manifest, ZIP contents and hashes. A mismatched checksum and five mixed build options were rejected.

## Repeat the checks

1. Use `scripts/Build-Android.ps1` separately with `-OfflinePilot`, `-PilotQA`, `-OnboardingQA`, `-OwnerPilot` and `-Tester`. Keep the labels and package IDs separate. The owner package keeps its original owner036 identifier to preserve its connection.
2. Before upgrading, run the 0.36 day-reopen check on the isolated start.journalqa package and reopen the fictional owner reply. Do not run synthetic checks on a participant installation.
3. Run `./scripts/Test-AndroidPilotUpgrade.ps1 -Serial $serial -Variant onboardingqa`, then repeat for `owner036`. Both require version 0.36 already installed. They use in-place installation and compare Android’s first install time. The offline check compares four synthetic preference files before first launch. The owner check only reopens a fictional reply and loads available models.
4. In the fresh offlinepilot.journalqa instrumentation package run LiveChecks phases `first-day`, `day-reopen`, `discoveries`, `day-reopen`. Use the separate upgraded start.journalqa package for simulated consent, request, lock and export checks. Record the instrumentation result code for every phase.
5. Package only the offline APK with `./scripts/Package-AndroidTester.ps1 -OfflinePilot -ExpectedSha256 $hash` using its verified SHA-256. The kit contains the APK, trial card and checksum. No owner credentials, journal or signing key are included.

## Independent trial record

Use a participant code, phone model and build version. Record each task as independent, assisted, stopped or skipped. Include first hesitation, expected outcome, actual outcome and retest result. Avoid recording personal content. Check for a higher median after exercise, the exception and insufficient data in a shorter range if the optional pattern task is completed.

Stop the trial on missing data, unexpected access or a consent failure. Preserve the installation and record the failing step without copying private material. Fix and retest before resuming.

## Local APK fingerprints

| Build | SHA-256 |
| --- | --- |
| Offline trial | `18997DAE348330AE3195AEED50A9E2255DB54726F4C4B1193C78B0CDC1D8F17F` |
| Offline trial QA | `15B6F54EE736CDAC05A3DC967D8D217179E81171FE1159248E8FF7C9D935FB05` |
| Upgrade sandbox | `42054E37F53428527B53F4C2F6A3477233CFC0AC783BB1F38C04FC691254338F` |
| Owner | `70B61EA78604692343B4BDC2B722D401A97F8AF9E04C5A0154A105C4D167A7DC` |
| Private beta | `0F314C2B0682F8D65908377DF07F53E589B4B8F65EA2560D6A539DFDB05FCA67` |
