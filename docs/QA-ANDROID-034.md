# Android 0.34 (36) recovery checks

On 23 December 2026, an A069 running Android 17 and a T450H running Android 15 each restored an encrypted test backup from the other phone. Both phones preserved the restored records after app process restarts. These checks used fictional data in an isolated app. The [0.35 follow-up](QA-ANDROID-035.md) records real picker, device authentication and interrupted-write tests in the isolated app.

## What ran

- Source commit `4efb0d8528796d735fc2d9bbdb10c712cd1c99c84e72c4412d629ef8bf1eee5b`, Android SDK 35 and Build Tools 35.0.0, Java 17 target.
- Both devices ran the same signed offline APK, package `au.equinoxsolstice.enchiridion.restore.journalqa`, SHA-256 `FB0445C5536A386BB625F0A82746F1ABFA81CC85B284FCAA8464F9B88E359F87`. The separate package leaves existing journal and QA installations intact.
- The ordinary private tester APK compiled and passed signature and manifest checks. Only the offline instrumentation build was installed for these checks.
- All 13 Java host suites and 21 JavaScript tests passed. Nine simulated provider failures covered unavailable storage, permission denial, full storage, interruption, flush and close errors, failed readback, truncation and altered bytes.

## Replacement-phone results

| Test | A069 to T450H | T450H to A069 |
| --- | --- | --- |
| Save, close and read back through Android’s Downloads provider | Passed | Passed |
| Transfer the encrypted bytes over USB and compare before opening | Passed | Passed |
| Restore with the password into empty test storage | Passed | Passed |
| Restart, check every portable record and open the same file with the recovery key in separate empty storage | Passed | Passed |
| Restart again, check both restored copies, change a record and confirm the next restore preserves that edit | Passed | Passed |

Each fixture covered a leap-day entry, weekly through yearly reviews, a journal draft, a practitioner report draft, a custom tracker, units, visibility and a saved reply. Reminder time and AI consent stayed behind. The test used temporary, unpublished Downloads rows and deleted them after readback. It transferred encrypted files through ADB and used separate preference stores within the test app. It did not use cloud sync, reset a phone or create new Android users.

## App checks

Both phones passed 84 appointment checks covering independent GP and psychologist drafts, dated evidence, edit and delete behaviour, reviewed sharing and backup round trips. Each passed 81 backup screen checks, including a wrong password, cancellation, matching data, a missing report draft and a conflicting edit. Both passed 62 restore, lock and write checks. The instrumentation supplies test results for the credential prompt and file picker. No report was sent.

On each phone the interruption test held the worker after its first durable write, then started a new app process. The status stayed hidden behind the app lock. After the simulated unlock, the app reported an incomplete restore and waited for an explicit retry. The original data matched after retry. Both phones passed the eight setup checks and 17 checks after restart.

The earlier backup test tried to restore over an identical journal. The revised test checks that a match has no restore button, then uses empty storage for the confirmation flow. On the T450H, encryption took longer than the original screen timeout. Only the progress view keeps the display awake, and the test allows extra time for password operations.

Both phones also passed checks for writing and retrying a failed save across restarts, manual app locking, unreadable record protection, large-text layout, milestones, search filters, Discoveries and offline Ask My Journal. The A069 additionally passed calendar navigation, review flow, charts, journal search and Insights checks. Its first question run ended without a result. After the USB connection returned, all 84 checks passed. No live account or inference was used.

## Recovery behaviour

- Before making a new encrypted file available to the document picker, decrypt it with the password and the recovery key independently and compare the opened content to the snapshot. The encrypted format is unchanged.
- Recovery keys are labelled with a unique suggested backup filename. Store the key separately from the file, accessible without the original phone.
- The backup screen leaves an unconfirmed-write marker before opening the document output stream. Close and byte-exact readback must succeed before clearing it. A failed write or interrupted worker can leave an incomplete file. Preserve earlier copies. This marker does not prove that a remote document provider has actually synchronised a file.
- Preview identifies missing or differing categories without showing the content. If any category conflicts, the app blocks the entire restore. Each stage checks the current data again before proceeding.
- Check either credential, retry an unsuccessful unlock without choosing the file again, and optionally check the other credential. Both are shown as verified only when they opened the same encrypted bytes. The session records no credentials or verification history on disk.
- Take a guarded read-only snapshot of journal records, report drafts, tracker settings and saved summaries. If a guarded journal write is active, retry creating the snapshot. Restore still uses the staged, conflict-preserving approach from 0.32. It is not transactional across the three stores.

## Repeat the two-phone test

Use Windows with Android SDK 35, Build Tools 35.0.0, Android Studio’s JDK and the existing development signing key. Select exactly two authorised phones running Android 10 or later for scoped Downloads access. The test signs a dedicated, offline APK and installs it in place only under its own package name.

```powershell
adb devices -l
$phones = @('FIRST_SERIAL','SECOND_SERIAL')
./scripts/Test-ReplacementPhones.ps1 -Serial $phones
```

The test checks the APK identity and permissions before installation. A failed installation should be investigated in place. Do not uninstall another build, clear app data or change signing keys to make the test pass.

After the transfer run, use the same installed package for the app checks.

```powershell
$runner = 'au.equinoxsolstice.enchiridion.restore.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks'
$phases = 'appointment','backup','backup-ui','restore-return','prepare-restore-interrupt','verify-restore-interrupt'
foreach ($device in $phones) {
    foreach ($phase in $phases) {
        $output = adb -s $device shell am instrument -w -e phase $phase $runner
        $output | Write-Host
        if ($LASTEXITCODE -or !($output -match '^INSTRUMENTATION_CODE: -1$') -or
            !($output -match '^INSTRUMENTATION_RESULT: checks=Passed ')) { throw "Check failed for $phase" }
    }
}
```

## Manual procedure for a private beta release

Use fictional data and an empty tester profile for these checks. Keep passwords, recovery keys and journal contents out of test logs.

- Confirm and cancel the actual phone authentication prompt and Android document picker. Check the suggested filename against the separately stored recovery key.
- Restore a user-selected file in a fresh private beta profile. Repeat with the other credential in another fresh profile. Restart, reopen the file and compare the records before retiring the original device.
- Verify the unconfirmed-write warning after a genuine provider denial, insufficient space or interrupted write. Preserve the previous copy and confirm that only a successful retry clears the warning.

The [roadmap](ROADMAP-V1.md) and [0.33 reports checkpoint](QA-2026-12-22-android-033.md) describe the wider beta requirements.

## 0.34.1 offline self-test variant

The separate Android package `au.equinoxsolstice.enchiridion.selftest034` uses version 0.34.1 (37), a dedicated test signer, the Enchiridion Self-Test label and no Internet permission or browser callback. The ordinary 0.34 build configuration remains unchanged.

Choose **Menu → Backup & recovery → Run recovery test**. Temporary fictional preferences and an app-cache file exercise all five journal periods, two types of drafts, settings and saved replies. Two isolated targets are restored and compared, one per credential. A changed file must fail and a later edit must survive. Temporary records and files are cleared before success.

The self-test checks fictional data on one phone. The cross-device results above come from the separate two-phone procedure.
