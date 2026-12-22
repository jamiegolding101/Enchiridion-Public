# Android 0.34.2 recovery test

This guide covers the standalone 0.34.2 test APK. The ordinary app and backup format keep their existing versions. The [automated two-phone checks](QA-ANDROID-034.md) use a separate instrumented package.

The Android recovery APK workflow runs on matching development branch pushes. It compiles with SDK 35, runs five host suites, and signs an offline test APK with a new temporary key each run. Use the same artifact on both phones. Different builds cannot update each other. Never remove an existing journal to install a test. The test package ends in .recovery034.

## Two-phone check

1. Extract the zip on Windows. With Android platform-tools installed, connect only the two test phones by USB, unlock both and approve debugging. Run Test-Two-Phones.cmd and check the models. The launcher installs and opens the app. Use fictional records only.
2. Run Menu > Backup & recovery > Run recovery test on each phone. Record each result separately.
3. On A create a dated entry, draft, report draft and custom tracker. Include a saved summary if available. The offline rehearsal covers fictional summaries. Create an encrypted backup. Save the key separately. Transfer the encrypted file through the Android document picker and a shared storage location.
4. On a fresh B open Check or restore a backup, verify with the password, confirm restore, restart and verify the same file again. Expect a full match. Check dates and drafts manually. Repeat with the recovery key in a separate fresh Android user profile. Checking both credentials against an already restored journal does not count as two restores.
5. Change one entry on B and verify again. Expect a conflict and no replacement. A match compares current portable preferences only. It cannot prove durable storage or provider sync.

Physical device results, real picker cancellation, process death, full storage and provider checks remain pending under QA-ANDROID-034.md. Never record passwords, keys or journal contents in test logs.
