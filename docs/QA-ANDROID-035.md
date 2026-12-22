# Android 0.35 (44) privacy and recovery checks

On 23 December 2026 we tested the A069 on Android 17 and the T450H on Android 15. Both ran the offline package `au.equinoxsolstice.enchiridion.restore.journalqa`. The installed personal and earlier QA packages were left in place. All journal records used for the checks were fictional.

The 0.35 work integrates the desktop PIN verifier, persistent attempt limits, timer policy, dialog input handling and editor safeguards with the existing report drafts and recovery code. It adds PIN setup and verification screens, optional Android biometric unlock, reauthentication for changes and a choice of immediate or timed locking when switching apps. Reminders omit the journal period and request secret lock-screen visibility.

## Real device checks

| Check | A069 | T450H |
| --- | --- | --- |
| Save and select a file in Downloads with the Android picker and actual screen-lock confirmation | Passed | Passed |
| Restore using the password and independently using the recovery key, then compare both sets after restarting | Passed | Passed |
| Check both restored journals again after the 0.35 upgrade | Passed | Passed |
| Detect a deliberately truncated output, retain the warning and confirm a subsequent write | Passed | Passed |
| Terminate the app process during an open Downloads write, then check the warning marker in a new process and retry | Passed | Passed |
| Reject mismatched PINs, reject a wrong PIN, persist the failure across restart, unlock with the right PIN and reset attempts | Passed | Passed |
| Hide unfinished writing during a switch, resume within the timeout, lock after 30 seconds and recover the draft | Passed | Passed |
| Biometric availability and fallback | Real biometric unlock passed | Android returned status 12. The app hid biometric unlock and kept the screen-lock option. |
| Manual lock, interrupted restore, report drafts and reviewed sharing | Passed | Passed |
| Backup screen checks with 81 actions | Passed | Passed |

The guided check used the real save and open screens with a tester present. The test supplied a random password and used the generated recovery key in memory. It restored into two separate empty preference stores. The A069 also completed cancellation of the actual picker and authentication prompt. The T450H accepted the first prompt before the cancellation step finished. Its successful rerun started directly at authentication. The automated backup screen checks simulate cancellation on both phones.

The PIN setup automation supplied a successful phone confirmation, while the biometric test used Android’s actual prompt. The first test mistook a dialog title for the PIN entry screen. The corrected test waits for the unlock instructions before checking persistence. The T450H takes substantially longer for password operations. Keep the progress screen open.

## Reproduction

Build with Android SDK 35 and Build Tools 35.0.0 using `./scripts/Build-Android.ps1 -RecoveryQA`. Install only the resulting offline package on explicitly selected test phones. The example below uses an already installed sandbox. The privacy phases reset only that package’s test privacy preferences.

```powershell
$runner = 'au.equinoxsolstice.enchiridion.restore.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks'
$phases = 'transfer-fail','transfer-retry','transfer-interrupt','transfer-resume','privacy-setup','privacy-verify','privacy-idle','privacy-biometric','manual-lock','restore-return','prepare-restore-interrupt','verify-restore-interrupt','appointment','backup-ui'
foreach ($phase in $phases) {
    $output = adb -s $serial shell am instrument -w -e phase $phase $runner
    $output | Write-Host
    if ($LASTEXITCODE -or !($output -match '^INSTRUMENTATION_CODE: -1$') -or
        !($output -match '^INSTRUMENTATION_RESULT: checks=Passed ')) { throw "Failed $phase" }
}
```

Set `$serial` to the selected phone before running. For the guided test, run `field-recovery` with a tester present. Cancel the first picker and first authentication prompt, then approve the next one. Save the proposed filename under Downloads, select the same file and authenticate. Use `field-save` to repeat the successful path alone. Run `field-verify` in a fresh process to compare the results. The test files saved through the picker contain fictional data and may remain in Downloads. The interrupted-write test removes its own pending provider row. See the [two-way transfer test](QA-ANDROID-034.md) for independent cross-device checks.

## Build evidence and limits

- Source commit `3c255ac090944ddca362b4a7699517713c02d55f196cbb7493b86d7175ef19c5`.
- Final offline APK SHA-256 `3D5DE298E7AEFBDA938D7E42459251723B5E189D9E7658E2D9A5A38FA8781D35`. The T450H PIN setup and restart tests ran on the preceding build before the hardware availability guard.
- Private tester APK SHA-256 `37438ED3AA3C4BAB2E79FC4F871E1CF95F1B2404CC260F8EF29F09F0B58B33C0`. Built and signature checked locally. The package was not installed or distributed.
- All 15 Java host suites and 21 JavaScript tests passed. The host tests cover full storage and denied writes. No phone was deliberately filled. The physical tests cover actual process interruption and a controlled short write against Downloads.
- These results cover a development build. They do not establish store readiness, cloud recovery or encryption of local journal records. PIN and biometric settings are local to the device.

See the [tester guide](TESTER-GUIDE.md) for setup and recovery instructions.
