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

## Before relying on a provider

Use only an isolated fictional journal and a private test folder. Check cancellation, real picker grants for both files, first save, A/B rotation over multiple scheduled runs, reboot, battery restrictions, no network, full quota, access revocation and disabling. Verify the copies from a second phone independently. Restore into empty test storage with each credential and compare dates, drafts, settings and summaries after restart. Record provider and OS versions and outcomes without credentials, document addresses or journal contents. Google Drive compatibility, long-running delivery, remote durability and replacement-phone restore remain open for 0.41.
