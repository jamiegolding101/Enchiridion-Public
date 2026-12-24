# Enchiridion 0.91 (59) · Android release decision

**HOLD — local candidate only. No public distribution.** The app keeps all features, including the experimental services. Nothing in this document authorises publishing, uploading or sharing it with external testers. A new decision and explicit owner approval are needed after the checks below pass.

## What changed

Menu → AI summaries now gives a connected user a 7-day or 30-day habit preview. Each period ends today. It includes enabled tracker values and custom habit names and units, excluding private writing, goals, future dates and period reviews. An empty range stays empty. Loading models contacts OpenAI without sending journal entries. Review the account, model and exact text, then tap Send to ChatGPT. A saved reply can be reopened from View latest summary. Existing full-journal, manual and custom flows remain available.

Daily layout is unchanged. The app now handles Android 16 Back callbacks for the tour and busy backup screen. Journal inputs request reduced keyboard learning and disable autofill. A new Privacy and data guide explains local records, disclosure, exports and deletion. It needs the approved policy before launch.

## Artifact and verification

- Local file — `build/Enchiridion-0.91-59-UNSIGNED.aab`
- SHA-256 — `634D93EDC836BA75CA0C39B0C0ADE50725B2AAD0FF2D737C60F80EAF9E5E9D4E`
- Application ID — `au.equinoxsolstice.enchiridion`. Confirm availability and version code in Play Console. This package has its own storage. It does not update the owner pilot or automatically transfer a journal.
- Minimum API 26, target and compile API 36. Built with SDK tools 36.0.0 and validated twice with bundletool 1.18.3. Both unsigned builds produced the same hash. The verified manifest includes four activities, only the journal launcher exported, no instrumentation or debug flag, system backup and cleartext disabled. APK selection from a development-signed test set succeeded for both device profiles. No production package was installed.
- Android QA used an isolated offline companion with the same main sources and target, separate storage, synthetic credentials and fictional entries. The companion includes instrumentation and lacks Internet access. It does not prove production sign-in, live inference, Wi-Fi operation or signed Play delivery.
- 20 Java host suites and 74 Node tests passed. The first Node run failed four Windows key tests because the default PowerShell path was absent. The complete rerun used the installed PowerShell 7 executable.

[All 24 device phases](PLAY-DEVICE-091.md) passed on each phone after retesting. This includes simulated single and multipart ChatGPT failures, sign-in renewal, PDF password and pagination tests, disconnected sharing and year history. See the [0.99 roadmap assessment](ROADMAP-099.md) for remaining milestones, including independent testing and the simulated A$15 practice plan.

## Feature review

| Area | Evidence and remaining checks |
| --- | --- |
| Daily, reviews and storage | Both phones passed layout, review, writing restart, failed-save retry, search, filters, milestones and calendar checks. Still check TalkBack, larger fonts, tablets, minimum API and interrupted upgrades. |
| Insights and questions | Both passed local discoveries, time windows, Ask My Journal and recent summaries. The habit tests verified both date boundaries, exclusion of writing, no submission during preview, exact prompt equality and reopening without resending. These patterns are for reflection and have no clinical validation. |
| Lock and recovery | Both passed manual lock, encrypted backup, conflict, backup screens and restore return. A069 initially failed after the test tapped a background screen and subsequent phases saw a pending outcome. The test now waits for foreground focus, pauses and resumes the activity, and verifies the lock before acknowledging. The pending notice was opened on relaunch and the failed phases passed on rerun. Real biometric, storage provider, scheduled rotation and replacement-phone trials remain. |
| Appointment preparation | Both passed fictional preparation checks. Recheck PDF rendering in independent readers, selected recipients, password handoff, expiry and withdrawal before use with real data. |
| Reminders | Verify notification opt-in, denial, lock-screen text, time change, reboot and delivery on the final signed package. |
| ChatGPT | The app currently requests a dynamic local client. Do not assume the publisher qualifies for general distribution. Confirm eligibility and approved client setup with OpenAI, then test real external accounts using fictional data, quota, cancellation and revocation. Validate the final consent and reporting routes. |
| Fern and sharing | The disconnected demo is illustrative. Fern Wi-Fi uses a public certificate paired to one computer and fictional patients. Keep it only in this held build until production pairing, identity, operations, consent, expiry, audit, security and privacy have been reviewed. There is no general practitioner network. |

## Reproduce locally

Run in PowerShell 7 from the repository root with Android Studio's JBR, Android SDK platforms and build tools 35 and 36, Node and the owner pilot's public Fern certificate. The direct SDK script is the verified all-feature path. The Gradle project alone does not register or provision Fern.

```powershell
$env:TRIAL_PWSH = Join-Path $PSHOME 'pwsh.exe'
node --test tests/*.test.mjs practitioner/*.test.mjs backend/*.test.mjs
./scripts/Test-AndroidHost.ps1
./scripts/Build-Android.ps1 -PlayQA
./scripts/Test-PlayCandidate.ps1 -Serial 'FIRST_TEST_DEVICE','SECOND_TEST_DEVICE'
./scripts/Build-Android.ps1 -PlayCandidate
```

Replace device placeholders with authorised test serials only. Test fixtures belong exclusively to the QA package. The Play build checks pinned downloads and uses a new staging directory, one public certificate and no test classes or signing key. The resulting bundle is unsigned.

## Before any upload

1. Resolve ChatGPT eligibility and Fern production readiness. Do not silently remove these features. Obtain independent security and privacy review of sensitive data flows, authentication, local storage, exports, backups, service access and dependencies.
2. Finalise [the privacy draft](PLAY-PRIVACY-091.md) with the operator and tested support address. Obtain approval for an accessible public policy page. Add approved text or link in the app. Reconcile the [listing draft](PLAY-LISTING-091.md), store images, reviewer instructions and declarations. A private website preview cannot serve as the public policy.
3. Confirm publisher account, app ID, relevant Play testing requirements and version code. Prepare a dedicated upload key in owner-controlled secure storage outside this repository and synced folders. Use Android Studio's Generate Signed Bundle or APK wizard to create the key, keep its alias and passwords in a password manager and verify a protected backup. Do not use the development keystore. Record the public certificate fingerprint.
4. Rebuild the reviewed candidate after changes and update the hash. Sign a separate copy with JDK jarsigner using the upload keystore, a separate output file and interactive password prompts. Verify with jarsigner -verify -verbose -certs and compare the signer fingerprint to the approved upload certificate. Run bundletool validate on the signed copy. Never put passwords in commands, source files or chat.
5. Exercise release-derived installs and upgrades with fictional data. Check first launch, Back, app lock, real storage and recovery, scheduled backups, reminders, offline use, accessibility and live integrations. Record failures and rerun after fixes. Obtain separate approval before any Play upload or distribution. Review Play's reports and any required testing before considering production publication.

## Official references

- [Target API requirements](https://support.google.com/googleplay/android-developer/answer/11926878) and [Android 16 behaviour changes](https://developer.android.com/about/versions/16/behavior-changes-16)
- [Android app signing](https://developer.android.com/studio/publish/app-signing) and [building from the command line](https://developer.android.com/build/building-cmdline)
- [Health apps declaration](https://support.google.com/googleplay/android-developer/answer/14738291) and [Google Play User Data](https://support.google.com/googleplay/android-developer/answer/10144311)
- [OpenAI integration overview](https://developers.openai.com/siwc/token-sharing-open-source) and [client registration and publication](https://developers.openai.com/siwc/request-client-id)
