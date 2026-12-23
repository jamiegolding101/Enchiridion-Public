# Android 0.41 (49) · Automatic encrypted backups

23 December 2026 · Development build · Use fictional records until provider and recovery testing is complete.

## How the code fits together

Start with [the tester walkthrough](TESTER-GUIDE.md#try-automatic-backups-with-fictional-data). All Java files below live under [the Android app source directory](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev).

1. **Ask first.** In `BackupActivity.java`, follow `explainAutomaticBackups`, `chooseAutomaticFile` and `confirmSeries`. The owner confirms the device lock, selects two new documents, saves and re-enters the entire recovery key, and confirms a password. Cancelling before activation may leave empty documents. Manual backups remain available.
2. **Remember permission.** In `AutomaticBackup.java`, `enable` asks Android to keep access to just the chosen documents and schedules a daily job. The file addresses are called URIs. The app stores them locally alongside protected credentials and progress. The Android Keystore holds the phone key used to protect these credentials. Background access means an already authorised backup can run while the journal screen is locked. Turning the feature off cancels the job, removes the device key and releases the grants. A write already underway may finish.
3. **Make a portable copy.** `seal` reads the same journal snapshot as manual backup. `BackupCrypto.sealChecked` encrypts the data and independently tests opening it with the password and recovery key before it reaches storage. Both documents use the same user credentials. Each new encrypted copy has fresh file encryption material. No phone key is needed on the replacement device.
4. **Preserve a fallback.** In `BackupRotation.java`, index 0 is A and index 1 is B. The first write goes to A, the second to B, then back to A. Each file has a stored fingerprint, called a hash, so the app can detect unexpected changes before writing. The previous copy must still match. The target must be empty on first use or match its previous fingerprint. A provider can change independently between checks. Keep a separate manual backup.
5. **Check the result.** `BackupWrite.save` reopens the file and compares every byte. The app records the time only after that check succeeds. A failed or interrupted operation leaves a warning. If the target now contains unexpected bytes, keep the files and set up a new pair. The status warns after 48 hours without verification or if the phone clock moved behind the last success.

Android’s [document picker](https://developer.android.com/training/data-storage/shared/documents-files) lets the owner choose a provider. The app has no direct Google Drive connection. File readback may come from a local cache. It cannot confirm remote sync. Android controls the actual time of [periodic jobs](https://developer.android.com/reference/android/app/job/JobInfo.Builder#setPeriodic(long)). Offline devices can miss a scheduled opportunity.

## Evidence

- `./scripts/Test-AndroidHost.ps1` passed 18 Java suites. [BackupRotationChecks](../tests/BackupRotationChecks.java) passed 23 checks including a simulated full destination, revoked access, cancellation, truncation, an external edit, a missing previous copy, stale status and independent unlock methods.
- Signed development APKs passed signature verification. The offline trial ZIP passed the manifest and content checks. That variant omits automatic backups, network access and the job service.
- The A069's isolated `start.journalqa` installation upgraded from 0.39 to 0.41 in place. Four preference file hashes matched before upgrade, after upgrade and after the test. The owner installation stayed at 0.39.
- The device phase `automatic-backup` passed eight checks with the existing fictional journal. It used the real Android Keystore, reopened protected settings, created a portable encrypted snapshot, checked both credentials against the original records and removed test settings. It did not grant cloud access or schedule an export.

## Two-phone Google Drive checks · 23 December 2026

Both Owner installations upgraded in place from 0.39 (48) to 0.41 (49). The package signer matched before installation. Both original install times stayed the same and both installed APKs matched the signed Owner build, SHA-256 `8256E58897F875861033CC62F720883141D71B22A97AE1C4137067AECCD48670`. Neither Owner journal was opened or enrolled in automatic backups.

The A069 ran Android 17. The T450H ran Android 15. Both had Drive 2.26.502.0.all.alldpi. All transfers used the separate recovery test package and a fictional leap-day journal. Its password and recovery key are public test constants. Never put personal records into this test.

1. **Computer-assisted round trip.** Each phone exported an encrypted fixture. Both files went through Google Drive, were downloaded and checked byte for byte, then transferred to the opposite phone over USB. Both phones passed the password, key and restart checks.
2. **Direct Android round trip.** Both phones created two new documents in My Drive through Android's picker. Both obtained ongoing file permissions and completed the A, B, A sequence using the app's encryption, rotation and provider code. The test released the write grants. Each phone then opened the other phone's A document directly in Drive. Both received the exact SHA-256 of the third write. Only the expected fingerprint travelled through the computer during this download.

Both direct downloads passed all three recovery phases. The password and the recovery key each independently restored the file into separate empty test stores. Fresh processes verified all daily through yearly records, the unfinished journal draft, practitioner report, tracker settings and saved summary. Reminder time and AI consent stayed out. A conflicting restore preserved the later test edit. The tests used fresh stores inside the sandbox, without resetting either phone.

### Repeat the direct test

Use `./scripts/Build-Android.ps1 -RecoveryQA` and the `LiveChecks` runner in `au.equinoxsolstice.enchiridion.restore.journalqa`. Run `drive-picker` on each device. Choose My Drive twice and keep the generated filenames. The first Base64 fingerprint in the result identifies A. Convert its bytes to lowercase hex and pass it as the `expectedDriveHash` instrumentation argument for `drive-receive` on the other phone. Choose that A file. A mismatch stops the test before restore. After a match, run `transfer-password`, `transfer-key` and `transfer-verify` in separate processes. See [DriveCheckActivity](../qa/java/au/equinoxsolstice/enchiridion/dev/DriveCheckActivity.java) for the picker and [ReplacementChecks](../qa/java/au/equinoxsolstice/enchiridion/dev/ReplacementChecks.java) for the comparison.

### Repeat the schedule trial

Build with `./scripts/Build-Android.ps1 -ScheduleQA`. Install only the schedule APK for these checks. Its package is `au.equinoxsolstice.enchiridion.schedule.journalqa`. It has no launcher or internet permission. Drive handles network transfers through Android's document picker. The fixture and its password are public test data. Never use these files for a real journal.

Run each phase in a fresh process. Replace SERIAL with the chosen test phone and PHASE with the step name.

```powershell
$package = 'au.equinoxsolstice.enchiridion.schedule.journalqa'
adb -s SERIAL shell am instrument -w -e phase PHASE "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks"
```

1. Run `setup`, confirm the screen lock and save both new files in My Drive. Wait for a verified A. Check that job 4101 has a one-day period with a four-hour window. The original full-day window let Android queue a second write immediately during setup on T450H.
2. With the phone owner's permission, reboot and unlock. Check `adb -s SERIAL shell cmd jobscheduler get-job-state $package 4101` before opening the app. To exercise the service early, use `adb -s SERIAL shell cmd jobscheduler run -f $package 4101`. This bypasses timing and power constraints. Wait for the job to finish before starting instrumentation, which restarts the process.
3. Run `offline` after B succeeds. It opens both documents, compares the records and simulates a missing validated network. The service should request a retry without advancing the success time. Run the job again with connectivity and wait for a verified A.
4. Run `disable`. This simulates exhausted storage, releases the test grant for B, checks that the failed attempt preserves the previous success, and turns backups off through the screen. Run `disabled` again to verify cleanup after a process restart. For an interrupted trial, `stop` removes just this sandbox's schedule, grants and key. Drive documents remain.

### Schedule trial on 23 December

On T450H, the setup screen rejected a missing key and mismatched passwords. The initial write verified A. Android queued another write immediately with the original schedule. The test process ended during that second attempt, leaving an unconfirmed status and A's verified time intact.

After installing the timing fix and rescheduling the same pair, Android reported a 20–24 hour window. The job survived a physical reboot. Android killed the first early run under memory pressure. A second early run wrote B successfully. The ten checks in `offline` passed, including reading and decrypting both files, checking both persisted grants and confirming the retry request. Restricting background work for this package alone changed Android's scheduler state to waiting. Restoring the original allowed mode made the job runnable again.

The T450H online retry eventually verified A again after further process interruptions. The 22 checks in `disable` and five in `disabled` passed. The simulated quota refusal left the last success intact. Releasing access to B caused an unconfirmed attempt. Cancelling shutdown preserved the schedule, then confirming it removed both grants, the job, the saved configuration and the device key. The process restart confirmed cleanup.

On A069, two setup attempts used Downloads. Those schedules were stopped before the Drive trial. The Drive setup passed all 24 checks. Both file addresses belonged to the Google Drive provider, and A passed readback.

The A069 retained the 20–24 hour window through a physical reboot and verified B with the app closed. All ten offline checks passed. Android held the job while background work was restricted and allowed it again when the restriction was removed. An early online run verified A. The 22 failure and shutdown checks and five fresh-process checks passed.

Both phones ended with job 4101 absent, the sandbox background mode restored to allowed and no sandbox backup key or persisted file grants. The encrypted test documents remain in Drive and the A069 Downloads folder. Neither Owner app was changed in this trial. The fixed tester and Owner builds were signed locally. All 18 host suites passed.

### Limits of this trial

Both phones used the production backup screen and service in an isolated test package. Android ran the jobs early on command. A full unattended day, extended power-saving behaviour and automatic retry timing remain unverified. The offline check supplied a missing network signal to the worker. The quota check simulated a refused write without filling the account. The restriction test changed only the sandbox's background setting. Provider readback alone cannot prove each scheduled file reached a second phone. Keep an independent manual backup.
