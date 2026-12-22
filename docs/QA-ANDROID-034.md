# Android 0.34 (36) | Recovery development checkpoint

Private source candidate based on the 0.33 reports branch. No release, APK installation, real journal, paid service or cloud backup is authorised by this checkpoint.

## Implemented

- Before making a new encrypted file available to the document picker, decrypt it with the password and the recovery key independently and compare the opened content to the snapshot. The encrypted format is unchanged.
- Recovery keys are labelled with a unique suggested backup filename. Store the key separately from the file, accessible without the original phone.
- The backup screen leaves an unconfirmed-write marker before opening the document output stream. Close and byte-exact readback must succeed before clearing it. A failed write or interrupted worker can leave an incomplete file; preserve earlier copies. This marker does not prove that a remote document provider has actually synchronised a file.
- Check either credential, retry an unsuccessful unlock without choosing the file again, and optionally check the other credential. Both are shown as verified only when they opened the same encrypted bytes. The session records no credentials or verification history on disk.
- Take a guarded read-only snapshot of journal records, report drafts, tracker settings and saved summaries. If a guarded journal write is active, retry creating the snapshot. Restore still uses the staged, conflict-preserving approach from 0.32. It is not transactional across the three stores.

## Verification in the development workspace

- Java 21 compiler, source/target 17: parsing succeeded for all 12 Java source/test files checked.
- `BackupCryptoChecks`: passed password and recovery-key unlock, randomness, wrong secrets, changed header/wrapped keys/ciphertext and truncation.
- `BackupVerificationChecks`: passed seven state checks, including credential order, changed bytes and cancellation.
- `BackupWriteTest`: passed nine provider failure cases and subsequent verified retries, a simulated termination with warning retained, and refusal to start output if the marker cannot be created.
- Expanded Android instrumentation to restore a separate synthetic journal using each credential, compare saved entries/reports, settings and summaries, and check retry and verification UI. Expanded the host restore checks to exercise snapshot/write exclusion. These additional cases need the Android SDK or layoutlib and have **not been run**.
- No Android SDK or ADB server was accessible here. No APK or signed build, Android type checking, real picker, real storage provider, physical-device or cross-phone result is established. Prior 0.32 device results are not 0.34 passes.

## Run the offline sandbox

On a Windows development machine with Android SDK Build Tools 35.0.0, Android 35 platform, the existing JDK and development signing key, use the current 0.34 branch. Check the two phones are authorised and have a device screen lock for the credential flow.

```powershell
adb devices -l
./scripts/Test-Android-034.ps1 -Serial @('FIRST_SERIAL','SECOND_SERIAL')
```

Supply actual explicitly selected serials. One serial is also supported for a first pass. The script builds version 0.34 (36), checks the offline sandbox package and rejects Internet permission, prints the APK SHA-256 and tests only `au.equinoxsolstice.enchiridion.journalqa`. It uses the synthetic backup, UI, restore-return and paired process-interruption phases. It does not clear or uninstall the regular test app. Stop and retain evidence on failure. Device prompts and document selection in the sandbox are simulated.

## Prove replacement-phone recovery

Use dedicated empty test user/profiles with fictional data, not the only copy of a working journal. Record exact commit, signed APK hash, phone model/OS, date, destination provider and outcomes. Do not record passwords, recovery keys or real entries.

| Case | Expected result | Status |
| --- | --- | --- |
| Create encrypted copy containing all review periods, drafts, report, settings and saved replies | Verified save, distinct filename and separate stored key | Pending Android |
| Check with stored password then recovery key | Both confirmed for identical file, no journal changed | Pending Android |
| Wrong credentials / damaged file / cancelled selection | No restore; meaningful error or return to menu | Pending Android |
| File provider denies access, runs out of space, truncates or interrupts a write | No confirmed success on reopening; preserve good copies | Pending real provider |
| Force interruption during restore | Incomplete result after relaunch/unlock; safe retry with same file | Pending sandbox and real phone |
| Transfer encrypted copy from phone A to empty phone B, restore via password | All dates, counts, drafts, settings and summaries match | Pending two phones |
| Restore independently via stored recovery key in a separate empty profile | Same data, distinct from password-only run | Pending two phones |
| Conflicting existing records or later edit | Restore stops without replacing the records | Pending Android |

Do not uninstall or erase a working journal to create a test profile. If a restore is incomplete, preserve the encrypted file, retry with the same file before editing, and compare original and restored records before retiring the original phone.

0.34 is not acceptance-ready until these recovery cases pass. See [the roadmap](ROADMAP-V1.md) and [0.33 checkpoint](QA-2026-12-22-android-033.md).

## 0.34.1 offline self-test variant

The separate Android package `au.equinoxsolstice.enchiridion.selftest034` uses version 0.34.1 (37), a dedicated test signer, the Enchiridion Self-Test label and no Internet permission or browser callback. The ordinary 0.34 build configuration remains unchanged.

Choose **Menu → Backup & recovery → Run recovery test**. Temporary fictional preferences and an app-cache file exercise all five journal periods, two types of drafts, settings and saved replies. Two isolated targets are restored and compared, one per credential. A changed file must fail and a later edit must survive. Temporary records and files are cleared before success.

Host tests passed with simulated preferences. This does not verify an existing backup, real picker, external provider, Android process restart or second phone. Keep the two-phone checks pending.
