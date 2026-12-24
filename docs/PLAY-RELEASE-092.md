# Enchiridion 0.92 (60) · Private release assessment

**HOLD for 0.99.** Android for adults in Australia. Draft trading name — Equinox & Solstice Health & Wellness. No publication, external invitation, billable service, production key or Play developer account was created. The original disabled Squarespace portal was updated and checked in contributor preview. The site remained private. No personal phone installation was upgraded.

## Patient control

The patient chooses the practitioner and the report contents. Appointment reports and saved-summary shares now offer an encrypted PDF instead of sending plain text. The patient can cancel, save a draft where available, save a password-protected file or explicitly approve sharing one. The password is conveyed separately. The app uses a private read-only provider with a random attachment address, a five-minute window to begin reading and no permanent attachment file. A receiving app may retain, copy or forward a downloaded file. The practitioner hub itself offers no forwarding, report upload or report storage.

The practitioner service does not authenticate a device selected through Android's sharing screen. Check the device and person together. A practice must decide which transfer methods are acceptable before any real use. The existing Fern pilot is separate, fictional and tied to the test computer. Do not confuse its expiring sessions with PDF copies.

## Checks completed

| Check | Result |
| --- | --- |
| Direct SDK build | Unsigned Android App Bundle validated with bundletool. Minimum API 26, target 36. The manifest check permits only the non-exported PDF provider with temporary URI grants. Demo modules remain present. |
| A069 API 37 and T450H API 35 | Each passed the 24 regression phases plus verification of writing across the 0.91 to 0.92 update, using the isolated offline QA application. A069 disconnected during preparation and passed after reconnection and a fresh preparation. |
| In-room report handoff | Both passed 97 appointment checks and actions. The chooser was intercepted. Tests rejected blank reports and missing approval, reset consent on cancellation, inspected the read-only attachment, confirmed a password is required and verified withdrawn source access. No external recipient received a report. |
| PDF compatibility | Poppler opened independent two-page fixtures from both devices with the fixture password and reported AES-256. All pages rendered. Final content appeared on the last page of the maximum-length examples, nine pages on A069 and seven on T450H. |
| Additional recovery evidence on 0.91 QA before upgrade | Both devices passed transfers in both directions using fictional encrypted data, password and recovery key, fresh process verification, conflict preservation, interrupted writes, interrupted restore, PIN setup, retry persistence and idle locking. These tests used isolated stores and controlled failures, not a wiped replacement handset. |
| Host suites | 20 Android host suites and 78 Node tests passed. The approved hub tests cover cross-practice and same-practice isolation, pending sign-in denial, activation expiry, reissue, stable dashboard creation, logout, revocation, session expiry and rejected uploads. |
| Browser | The Windows launcher started locally. Chrome initially rejected the form because its origin was suppressed. Changed referrer policy to same-origin and retained origin checks. Verified a fictional request, console approval, activation, sign-in and denial on direct navigation after logout. The later change allocating the page path at approval was covered by the final automated suite. The server was stopped. |

Bundle — [Enchiridion-0.92-60-UNSIGNED.aab](../build/Enchiridion-0.92-60-UNSIGNED.aab). SHA-256 — `EC2EC45B64B00E865B853C04072A5BAAE8234E2563C73AAA719A631748F80B9C`. Development-signed APK selection for both profiles succeeded. The selected test APK verified with apksigner. Play-signed delivery is outstanding.

## What Jamie needs to provide or decide

1. **Operator and Play account.** Confirm the legal business identity behind the trading name, a monitored support and privacy email address, an organisation phone number and website. Google requires an [organisation account for health apps](https://support.google.com/googleplay/android-developer/answer/10788890). Plan on this route for the described health features. Verify the matching [D-U-N-S and organisation details](https://support.google.com/googleplay/android-developer/answer/13628312) before registering. Registration currently has a [US$25 one-time fee](https://support.google.com/googleplay/android-developer/answer/6112435). Only the owner should accept terms, pay and submit identity documents. Keep passwords and identity documents out of chat.
2. **Practitioner access.** Choose who verifies practitioners and what evidence is accepted for each profession. Approve a hosting region, operating budget and service provider before external deployment. The [hub rehearsal](PRACTITIONER-HUB-092.md) is memory-only. Production needs protected persistent storage, owner MFA, verified work email, recovery, offboarding, monitoring and independent review. No shared accounts. Never place patient data on the website.
3. **Independent validation.** Recruit willing adults and practitioners for a fictional walkthrough using the [outreach guide](PRACTICE-CALLS-AU.md). Confirm device compatibility and test real receiving devices, cancellation and password handoff. Test accessibility, real biometrics, notification permissions, minimum Android support, provider recovery and two natural scheduled backup rotations. The isolated tests do not replace this.
4. **External approvals.** Confirm [public ChatGPT access](https://developers.openai.com/siwc/request-client-id), including approved client and plan eligibility. Review Australian privacy obligations, intended use and claims with qualified advisers. The [OAIC](https://www.oaic.gov.au/privacy/your-privacy-rights/health-information/what-is-a-health-service-provider) explains why small-business status alone may not determine coverage. Resolve the trial-only Fern components and simulated practice subscriptions before commercial launch. All features were retained as requested.
5. **Final packaging.** Confirm package availability, upload-key custody and a separate backup of that key. Use [Play App Signing](https://developer.android.com/studio/publish/app-signing). Complete the [privacy review](PLAY-PRIVACY-092.md), store declarations, [listing](PLAY-LISTING-092.md), [artwork review](../build/play-artwork-092) and [roadmap checks](ROADMAP-099.md). A live public privacy URL requires separate publication approval. Rebuild and test the signed release through authorised channels only. No upload or publication is authorised here.

## Repeat local checks

Use PowerShell 7 and the dependencies in [the 0.91 build record](PLAY-RELEASE-091.md). Run the following from the repository root. Replace the two test identifiers with authorised device serials only.

```powershell
$env:TRIAL_PWSH = Join-Path $PSHOME 'pwsh.exe'
node --test tests/*.test.mjs practitioner/*.test.mjs backend/*.test.mjs
node practitioner/build.mjs
./scripts/Test-AndroidHost.ps1
./scripts/Build-Android.ps1 -PlayQA
./scripts/Test-PlayCandidate.ps1 -Serial 'FIRST','SECOND'
./scripts/Test-ReplacementPhones.ps1 -PlayQA -UseExistingBuild -Serial 'FIRST','SECOND'
./scripts/Build-Android.ps1 -PlayCandidate
./scripts/Build-PlayArtwork.ps1 -Fixtures build/review092
```

The fixture folder contains local exports from the QA package only. The artwork script can run without that folder to generate the icon and feature graphic alone. The production sign-off check still rejects pilot components. Bundle validation alone is insufficient.
