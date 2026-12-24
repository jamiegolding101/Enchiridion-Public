# Android backup checks on the T450H

The spare phone ran Android 15 (API 35). The offline QA app targets API 36 and still displays 0.99 (67). Its package is `au.equinoxsolstice.enchiridion.play.journalqa`. The installed APK matched the local build by SHA-256.

`908167A572FDE3D0DEB84347F7EBEDE1C879A103BC730EB5DBB43B136B88B841`

## What the checks cover

The app used fictional records, separate test preferences and a private test document. The screens, encryption, read-back and record comparisons ran on the phone. Android device confirmation and document selection were simulated. The tests did not use a personal journal.

- **backup-review** passed 74 actions. Cancelling a report-only review left the original draft intact and never opened the picker. The second review showed one record for each of the five periods, a journal draft, a report draft and a saved summary. The new shortcut opened the saved document without a second picker. Replacing its contents after password verification stopped the recovery-key check and hid restore. Reopening the original bytes through the ordinary picker verified both credentials and the source still matched.
- **backup-ui** passed 94 actions. A report-only backup was saved after the warning. The shortcut rejected a wrong password, accepted the correct one and verified the recovery key. Cancelling restore left the destination empty. A conflicting report blocked restore.
- **restore-return** passed 62 return, lock and write checks. **manual-lock** passed 23 checks and screen actions.
- **backup** passed export, integrity, restore and conflict checks. Password and recovery-key restores produced matching test data in separate stores on this phone. A changed entry survived a refused restore.
- **Host coverage** passed all 20 Android suites. These include provider write failures, interrupted restores, journal conflicts, record counts and automatic rotation safeguards.

## Repeat on an isolated test phone

Build the offline companion with `./scripts/Build-Android.ps1 -PlayQA`. In PowerShell, set `$testSerial` to the spare test phone identifier after checking its model. Run the following from the repository root. The test script replaces the QA app in place and uses disposable test data.

```powershell
./scripts/Test-PlayCandidate.ps1 -Serial $testSerial -Phases 'backup-review','backup-ui','restore-return','manual-lock','backup'
```

## Remaining release checks

Use fictional records with actual device authentication, document selection and two independent storage destinations. Test access loss, provider failures and two scheduled rotations. Restore to a clean second device with each credential and compare the recovered data. Repeat with the final signed release. The QA results do not establish that any personal backup can be restored.
