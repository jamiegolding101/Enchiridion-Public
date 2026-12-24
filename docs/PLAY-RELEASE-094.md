# Enchiridion 0.94 (62) commercial preparation

**Release decision — hold.** The two Android bundles below are separate local builds. Neither is signed for distribution. The commercial preview isolates the patient app for evaluation. It does not change the agreed scope of 1.0. Production practitioner services, subscriptions and iPhone parity remain open on the [roadmap](ROADMAP-099.md).

## Choose the right file

| Purpose | Build and SHA-256 |
| --- | --- |
| Review the Android patient app without the practice trials | [Commercial preview](../build/CommercialPreview-Enchiridion-0.94-62-UNSIGNED.aab) • 50F4D08D89016B2B69925D324E48F196A574AFB1155986EBADCE43D45BE52923 |
| Rehearse all existing features with fictional records, including Fern | [Trial build](../build/Enchiridion-0.94-62-UNSIGNED.aab) • 474B119656B58A113410F2210D29B230582A3879DA9D77257E8FBC570BDB19DF |

Both bundles passed bundletool validation. Two separate commercial builds produced the same SHA-256 digest. A separate inspection of the commercial bundle verified the expected journal, backup, reminder and PDF classes. It rejected the trial bundle containing the paired computer certificate. A universal test APK generated from the commercial preview passed development signature verification and reported the expected app ID, version and target API 36. No store upload or release signing took place. Local builds are excluded from Git.

The owner installation and the Play app have different Android package names. Installing one cannot transfer the other's journal. Before switching, keep the existing installation, check its inventory, create an encrypted backup, and verify a restore on an isolated device. Compare entries, drafts, tracker settings and summaries. Never clear the original to resolve a conflict.

## Changes to rehearse

- In **Backup & recovery**, use **Check this journal** to count saved entries and reviews, journal drafts, report drafts and saved summaries in the current installation. A review of the local records cannot verify an external backup. Automatic rotation skips snapshots containing no journal records, even if settings or saved summaries remain. Manual export is still available.
- In **Prepare for appointment**, edit a report. **Show on this phone** displays only the edited text. **End review** returns to the editor. Sharing a protected PDF requires a separate decision. Confirm the recipient and receiving device in person. The dashboard cannot authenticate Android share destinations.
- In the [local owner desk](PRACTITIONER-HUB-092.md), suspend an active account. Confirm that an old browser session fails. Restore access after verification and sign in again. A password reset invalidates the old credentials and requires a single-use code. The dashboard address stays the same. This does not affect Squarespace sessions or previously received files.
- On iPhone, the report and saved-summary editors now have a full-screen review and an explicit switch for sharing plain text. Check that editing or leaving the app clears approval. This is source work only. Protected PDF delivery, recovery and app-lock parity remain open.

## Validation record

- 91 Node tests and 20 Android host suites passed. They use fictional data and include account separation, session invalidation, recovery across restarts, backup handling and report controls.
- All 13 iPhone source files and the UI test file passed Tree-sitter syntax parsing. Four mocked export tests passed. There was no SwiftUI build, simulator, physical iPhone run or App Store submission.
- The T450H passed all 24 phases of the separate offline Android QA app, including 86 backup screen actions and 107 appointment checks and actions. The tests covered the local inventory and the empty snapshot decision. They did not exercise two real scheduled rotations. A069 was disconnected for this run. No personal installation was updated.

## Before independent testing

Use fictional records only. Retain the build hash, platform version, anonymous participant role, outcome and first obstacle. Keep journal text, names, passwords, codes and contact details out of test results.

| Test | Evidence needed to advance |
| --- | --- |
| Android recovery and privacy, 0.32–0.35, 0.39–0.41 | Test interrupted saves, day and time changes, reminder withdrawal, biometric cancellation and fallback, two real scheduled rotations and clean-device restoration with both unlock methods. Repeat on a final signed upgrade. |
| AI and beta, 0.36–0.38 | Confirm approved client access and supported plans. Independently test sparse history, contradictory samples, cancellation, quota and withdrawal. Compare every answer with the user-approved evidence. |
| Patient handoff, 0.50–0.70 | Test a cancelled handoff and wrong device, then a real transfer of a fictional PDF. Confirm the patient can decline. Test separate service identities, revocation, audit history and failure recovery before relying on remote links. |
| Practitioner network, 0.70–0.90 | Verify professional identity, hosting and access boundaries. Exercise password recovery and MFA, backups, incident response and account departure. Test billing, refunds, cancellation, consent for goals and independently approved AI requests. Use [paired pilot tasks](PRACTITIONER-PILOT.md) only with the trial build. |
| Launch, 0.99–1.0 | Confirm operator details, monitored contact, support process, reviewer access and approved privacy URL. Obtain independent security, privacy and compliance review. Resolve findings, verify signing custody and final distribution tests, and obtain owner approval. |

## Review material and build commands

Review the [Android listing](PLAY-LISTING-094.md) and [privacy draft](PLAY-PRIVACY-094.md) specifically against the commercial preview. Earlier artwork needs comparison with the final UI. The [0.92 record](PLAY-RELEASE-092.md) documents historical trial and device results.

Run the following separately in PowerShell from the project root. Only the trial candidate needs the local Fern certificate. The commercial preview should reject that certificate.

~~~powershell
./scripts/Build-Android.ps1 -CommercialPreview
./scripts/Test-CommercialPreview.ps1 -Bundle build/CommercialPreview-Enchiridion-0.94-62-UNSIGNED.aab
./scripts/Build-Android.ps1 -PlayCandidate
./scripts/Build-Android.ps1 -PlayQA
./scripts/Test-AndroidHost.ps1
$env:TRIAL_PWSH = Join-Path $PSHOME 'pwsh.exe'
node --test backend/*.test.mjs practitioner/*.test.mjs tests/*.test.mjs tests/*.test.cjs
~~~
