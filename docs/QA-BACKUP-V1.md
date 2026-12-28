# Android backup checks on the T450H

## 25 December 2026 · Read failures and recovery rehearsal

**Development evidence only.** One T450H, Android 15 (API 35). No personal journal or second handset was used. The offline companion `au.equinoxsolstice.enchiridion.play.journalqa` still displays 0.99 (67), target API 36. The app has no Internet permission. Its signer, runner target, installed digest and original install time were checked across the in-place updates.

- **Baseline limitation:** before the first update, `verify-update` stopped because its specific completed-journal fixture was absent. This is not a failed retention comparison. The separate notes, settings and summary test files used by `BackupChecks` were present and byte-identical across each install. No claim about a whole-journal upgrade follows from these three files.
- **Regression reproduced:** with the new tests but the old app behaviour, `backup-access` and `backup-read-error` both failed the storage guidance assertion. The UI treated the storage fault as a password problem. Neither test observed a restore write.
- **QA correction:** an initial rehearsal build (`8a3b69b1a2ed6093105bbf0ae0d746751497a913cef38eb4d1490edbe005863b`) passed the checks, but review found a test-only ambiguity. If closing the source failed, the provider could mark an interrupted read as delivered even though it had not returned a stream. Do not use this build as proof of the interrupted read. The corrected fixture closes the source before creating the pipe and records delivery only after setup succeeds. The rehearsal also checks the exact picker sequence: open (cancel), create, open.
- **Android host:** all 20 suites passed before and after the change. The first launch used the wrong `tar.exe`; using Windows tar resolved PDFBox extraction. **Other platforms:** 94 Node tests passed (Node 24, PowerShell 7, temporary trial storage), plus four mocked iOS export tests. The iOS shell and Python scripts parsed. This was not an Xcode build, iPhone test or live service trial.

### Results on the spare

Tested source: [5ccfc94](https://github.com/jamiegolding101/Enchiridion-Public/commit/5ccfc943bc0d817a48bf86c72d93f8a63216663efcb4817c945dbdaa0f32c505). **19 of 19 named phases passed**, plus the separate check that the real-prompt verifier rejects a rehearsal. Counts below include checks and screen actions, not separate test cases.

Installed APK SHA-256: `4f9119c910c3492fb259d9980956d4e86f2de7a0b3ff45feb5a70c2adf4570ca`. This is a development-signed APK, not a release bundle. The final build used the SDK tools directly with the generated PlayQA manifest, freshly compiled resources, Java 17 target, D8 and SDK 36 build tools. Signing (v2/v3) and alignment passed. The tests ran by serial-bound instrumentation, not the unfiltered default test suite.

| Check | Observation |
| --- | --- |
| `backup-access` · 70 checks and actions | The password opened the file and restore was available for an empty test destination. The private provider then denied access on the recovery-key read. The app explained how to select the file again. |
| `backup-read-error` · 70 checks and actions | The key worked first. The private provider sent one byte then reported a stream error on the password read. The app reported an incomplete read, not a wrong password. |
| `field-rehearsal` → `field-rehearsal-verify` | Simulated picker and screen-lock cancellation, then simulated approval, save, reopen, both restore paths and matching stores in a new process. As a negative control, `field-verify` rejected this rehearsal at the prompt-type check. It cannot count as real prompt evidence. |
| `backup-review` (74 actions), `backup-ui` (94 actions) | Pre-save cancellation, inventory, changed file refusal, draft-only save, wrong password, both credentials, cancelled restore and report conflict all passed. |
| `restore-return` (62), `manual-lock` (23), `backup` | Return, lock and write checks passed, as did export, integrity, independent restores and conflict protection. |
| `prepare-restore-interrupt` (8) → `verify-restore-interrupt` (17) | Interrupted after the settings write. On restart, the partial result stayed hidden until simulated unlock. No automatic retry. Retrying the same data completed the missing records. |
| `transfer-fail` → `transfer-retry`, `transfer-interrupt` → `transfer-resume` | Android’s real Downloads provider, using unpublished test documents. The warning survived a short write and a separate process interruption. Each retry verified a fresh write. No external picker or cloud storage was exercised. |
| `transfer-export` → `transfer-password` → `transfer-key` → `transfer-verify` | The same encrypted bytes were copied inside the sandbox on one phone. Both restores survived process restarts. All five periods, a journal draft, report draft, tracker settings and saved reply matched. Reminder settings and AI consent stayed out. A later edit survived a refused conflicting restore. |

Both fault tests counted the successful save readback and the first credential read before injecting the fault. Each confirmed one failed read, no verified screen, shortcut or restore control, an unchanged file and source, and three empty destination stores. The submitted field was cleared, excluded from saved view state and neither credential appeared in the resulting text. This checks the UI, not all process memory. A fresh picker and device confirmation were required. Reopening the same bytes verified only the new credential until the other one was entered again. The picker and device confirmations were simulated.

## Earlier baseline · e1f83bb

The spare phone ran Android 15 (API 35). The offline QA app targets API 36 and still displays 0.99 (67). Its package is `au.equinoxsolstice.enchiridion.play.journalqa`. The installed APK matched the local build by SHA-256.

`908167A572FDE3D0DEB84347F7EBEDE1C879A103BC730EB5DBB43B136B88B841`

### Baseline coverage

The app used fictional records, separate test preferences and a private test document. The screens, encryption, read-back and record comparisons ran on the phone. Android device confirmation and document selection were simulated. The tests did not use a personal journal.

- **backup-review** passed 74 actions. Cancelling a report-only review left the original draft intact and never opened the picker. The second review showed one record for each of the five periods, a journal draft, a report draft and a saved summary. The new shortcut opened the saved document without a second picker. Replacing its contents after password verification stopped the recovery-key check and hid restore. Reopening the original bytes through the ordinary picker verified both credentials and the source still matched.
- **backup-ui** passed 94 actions. A report-only backup was saved after the warning. The shortcut rejected a wrong password, accepted the correct one and verified the recovery key. Cancelling restore left the destination empty. A conflicting report blocked restore.
- **restore-return** passed 62 return, lock and write checks. **manual-lock** passed 23 checks and screen actions.
- **backup** passed export, integrity, restore and conflict checks. Password and recovery-key restores produced matching test data in separate stores on this phone. A changed entry survived a refused restore.
- **Host coverage** passed all 20 Android suites. These include provider write failures, interrupted restores, journal conflicts, record counts and automatic rotation safeguards.

## Repeat on an isolated test phone

Use only the authorised spare and the offline `play.journalqa` application. Preserve the previous QA APK before building. In PowerShell, run `./scripts/Build-Android.ps1 -PlayQA`. Check that the candidate and installed app have the same QA package and signer, with target API 36, no Internet permission and the `LiveChecks` runner. Stop if the installed version would be downgraded, if the target is uncertain or if a previous run left an unresolved restore. Never clear or uninstall an app to make a test pass.

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$testSerial = Read-Host 'Authorised spare only'
if (!$testSerial -or ((& $adb -s $testSerial shell getprop ro.product.model) -join '').Trim() -ne 'T450H') {
    throw 'Stop: confirm the spare before installing anything.'
}
# In-place QA update. Keep console output private; do not copy device identifiers into evidence.
./scripts/Test-PlayCandidate.ps1 -Serial $testSerial -Phases 'backup-access','backup-read-error','backup-review','backup-ui','restore-return','manual-lock','backup','field-rehearsal','field-rehearsal-verify'
```

Require a `checks=Passed` result and final `INSTRUMENTATION_CODE: -1` for each named phase. The batch script collects failures. Run dependent phases individually if an earlier failure must stop the next phase, and preserve failed state. Compare the installed base APK SHA-256 to the tested build. The companion has no launcher icon; do not open a different journal to look for the new controls.

### Extra checks with one phone

Use separate `LiveChecks` processes on the same verified APK. These tests deliberately interrupt fictional work. Do not repeat a setup phase over a pending run. If the first phase succeeded and the connection dropped, inspect the state before resuming with its matching verification phase.

- **Interrupted restore:** `prepare-restore-interrupt` → `verify-restore-interrupt`. Verify the partial write, lock screen, no automatic retry and successful recovery of missing data.
- **Android Downloads:** `transfer-fail` → `transfer-retry`, then `transfer-interrupt` → `transfer-resume`. These use new, unpublished test documents. Check the warning after a short write and after process death, followed by a verified write to a fresh document.
- **Same-phone restore:** start `transfer-export` only when the sandbox has no pending transfer or cached input/output. Within this QA package alone, copy the generated encrypted `cache/transfer-out.enc` to a previously absent `cache/transfer-in.enc` without overwriting. Compare the bytes before running `transfer-password` → `transfer-key` → `transfer-verify`. No files need to leave the spare. This checks fresh processes and separate stores, **not** a new phone or an independent device keystore.

## Owner-operated checks

**Not part of the automated run.** Use only fictional data and agreed test storage. No screenshots, journal text, keys, filenames, account information or device identifiers in the evidence. The phone owner handles all private prompts on the device. Do not run another installation or phase while a prompt is open.

1. On the verified PlayQA build start `field-recovery` with the owner present. Cancel the first Android file picker, then cancel the first screen-lock prompt. Confirm the next screen-lock prompt privately. The runner generates disposable credentials and prepares a fictional backup.
2. Choose a **new** document. Never select an existing backup for writing. Reopen that same test document in the Android picker and confirm the device lock again. The password path uses the app’s restore screen. The key path opens the provider bytes independently in the test harness. Both use separate test stores.
3. Only after that phase passes, run `field-verify` in the next process and compare the stores. Repeat the pair for a second independent approved destination. This exercise does not retain the temporary credentials for later recovery. Keep independent known-good backups separate.
4. Test provider access withdrawal and offline retry separately. Do not remove access to personal files or change global phone settings for a test. The older [scheduled job tests](QA-ANDROID-041.md) used a different sandbox and early execution. Do not switch packages. Two natural scheduled rotations are still required.
5. `Test-ReplacementPhones.ps1` installs on **both** targets. Do not run it without two explicitly authorised test phones. For the Play QA variant use `-PlayQA`; the default targets a different package. Check each serial, app and signer before any installation. Separately repeat real provider recovery to clean storage on the second device. Recheck the final signed release before relying on it.
