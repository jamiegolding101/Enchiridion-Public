# 0.90 · Combined Android and practitioner rehearsal

24 December 2026 · Equinox and Solstice · Fictional data only

## Appointment lengths · build 58

New Wi-Fi approvals default to **60 minutes**. Choose **15 minutes** for a shorter visit or **5 minutes** for a quick check. Changing scope or duration clears approval. The 75-minute computer trial includes setup time. Start a fresh trial if less than an hour remains and a full hour is needed. The earlier deadline always wins. Leaving, withdrawing or confirming **Back to journal** ends access early. Prior phone builds retain their five-minute limit.

Both Owner and BackendQA 0.90 (58) built successfully. All 68 Node tests passed. Controlled clocks verified the 5, 15 and 60 minute boundaries, early withdrawal and the legacy five-minute limit. A full hour on a physical device remains unmeasured.

## Original rehearsal scope · build 57

The two physical Android phones run BackendQA 0.90 (57). Both retained their original installation times and matched the same test APK. The everyday Owner apps remain on 0.85. The practitioner runs the Fern Practice inbox on the computer. The two phones take turns as Riley. A different fictional patient occupies the other phone to check isolation. Pairing the same identity twice in one trial is deliberately disallowed.

The fixed Riley example uses the same report calculation as the spare phone. No phone journal or saved draft is read by this rehearsal. A statement-only copy excludes every measurement. A full copy includes the following two periods in a single approval.

| Daily average | 29 Oct – 25 Nov | 26 Nov – 23 Dec | Coverage in each period |
| --- | ---: | ---: | ---: |
| Sleep | 6 h 15 min | 7 h 15 min | 24/28 |
| Exercise | 15 min | 35 min | 24/28 |
| Mood | 2.5 / 5 | 3.5 / 5 | 28/28 |
| Energy | 4.5 / 10 | 6.5 / 10 | 28/28 |

Riley must withdraw the whole approved comparison to remove the earlier period. The separate earlier-week switch belongs to Maya and Noah. No individual morning or explanation for tiredness can be inferred from Riley’s two averages.

## Squarespace and the paired computer

In Squarespace Pages (private link omitted), select **Not Linked → Practitioner portal → Riley Hart**. This existing 0.85 page is a static walkthrough. Confirmed the question, both periods, all eight averages and coverage in desktop and mobile preview. The disclosure opens a question for discussion and explains what the averages cannot show. The site stayed private and the page stayed disabled.

During the timed trial **Open Android inbox** reached the local inbox on this computer. A new browser tab required pairing even while two reports were active in the test session. It showed no patient list or report. The web page does not receive phone records, host a practitioner login or react to phone withdrawal. Those checks belong to the separate paired inbox.

## Engineering results

**Seven combined rounds passed. Both Android versions also passed separate real five-minute checks.** The A069 Wi-Fi-only session used Riley’s statement. It was listed 134 ms before expiry. The inbox then emptied, both reopening attempts returned HTTP 404 and the phone disconnected. The computer could not independently inspect the final phone screen. A shared two-patient timer is a separate isolation experiment outside the Android version comparison.

| Scenario | Evidence |
| --- | --- |
| Riley statement only | Passed on both models. The free inbox received only the approved statement. Both opening receipts and withdrawal checks passed. |
| Goal negotiation | Passed on both models. Riley countered with two walks. Sam accepted version 2 with the same review date. One completion appeared only after a separate phone action. |
| Report scope | Passed on both models. Each eight-week report matched the expected copy. The other phone left the screen and its previous report could no longer open while Riley’s visit continued. |
| Offline preparation | Passed on both models. Sam requested and reviewed a question, then the coverage. The second draft required fresh review. The phone showed two requests. Withdrawal removed the draft and blocked another request. |
| Simulated ChatGPT | Passed on both models. The runner checked approved sources, refused a repeated send, confirmed review on the phone and verified the draft disappeared on withdrawal. |
| Local billing | Passed on both models. Simulating AUD $15/month gave no preparation consent. Refund removed dashboard access and left the approved copy readable. No Stripe environment was contacted. |
| Visit changes | Moving the visit on T450H and cancelling it on A069 both blocked subsequent access. Maya and Noah also passed the separate earlier-week and goal checks. |

All 64 Node tests and 20 Android host suites passed. The Node inbox tests run the actual button handlers against a test page. They also check that plan changes cannot expand a statement-only copy, fresh reports start without preparation permission and stopping ChatGPT does not revoke independent offline permission.

### Browser and timing observations

- In the first browser round, the T450H approved Riley’s report. The desktop browser reached the local inbox through the Squarespace link, displayed both periods, showed a simulated reply, sent the review receipt to the phone and cleared the copy after withdrawal.
- The offline model selector originally appeared alongside the real ChatGPT credit warning. The QA account now explicitly identifies simulated requests and uses **Simulate reply locally**. The live path retains its provider and credit warning. Both paths are covered by tests.
- The first expiry assertion checked both reports seven seconds before the later deadline. Only one remained. The test now uses the earlier deadline to check that both reports are still present, then checks each invitation separately.
- A repeat recorded approvals 7.394 seconds apart. The A069 screen check stopped early and the computer subsequently listed only the T450H. A solo T450H run also lost its USB connection while the phones were being reconnected. These interruptions cannot establish expiry. The runner now checks for early loss every 20 seconds.
- Replaying that gap with a controlled service clock passed. One millisecond before the first deadline both reports were listed. At the first deadline Maya lost access while Riley’s report still opened. At Riley’s deadline the inbox was empty. Both expired requests returned HTTP 404.
- The T450H browser retest confirmed the local simulation label, preview, review receipt and cleared report. The first simulated response covered sleep and exercise only. The updated example includes mood, energy and the limits of the averages as well.
- After reconnecting the A069, the Squarespace link opened the local pairing page. The approved report, preview and simulated response matched all four pairs of averages and both coverage counts. The browser showed “No report open” after the phone confirmed review and withdrew. A further two-phone simulation with Riley on the T450H passed the expanded response checks.
- The T450H completed a separate real five-minute trial with Riley. The phone showed “Access ended” and the inbox refused to reopen the copy.
- In the final paired retry (`node practitioner/check-wifi.mjs -expire -swap`), Riley on A069 and Maya on T450H were approved 6.186 seconds apart. Both were active at 90 seconds. Before the 110-second check the A069 instrumentation stopped and Android device discovery listed only the T450H. The test stopped early. Repeat this command with a stable A069 connection to verify both screens and reopening attempts after the real deadlines.

### What Sam saw in the A069 rehearsal

The following is the local simulated draft, with source numbers referring to Riley’s approved statement and report.

> **Priority** · Some mornings still feel tiring despite longer walks [1].
>
> Sleep rose from 6.25 to 7.25 hours and exercise from 15 to 35 minutes, each logged on 24/28 days per period [2].
> Mood rose from 2.5 to 3.5 out of 5 and energy from 4.5 to 6.5 out of 10, each logged on 28/28 days per period [2].
> These averages cannot identify which mornings felt tiring or why.
>
> **Ask together** · What stands out about those mornings?

## Repeat the checks

Connect both unlocked phones over USB and the same private Wi-Fi as the computer. Close other Fern trials first. Use Node 24, PowerShell 7 and the Android SDK on the pilot computer. Build with `./scripts/Build-Android.ps1 -BackendQA` and use the matching isolated test installation. Run from the repository root.

```powershell
./scripts/Test-Practitioner090.ps1
./scripts/Test-AndroidHost.ps1
node --test --test-isolation=none practitioner/*.test.mjs backend/sharing.test.mjs backend/accounts.test.mjs tests/chatgpt-plan.test.mjs
```

The script opens a fresh trial per round. The final round takes five real minutes. To run that round separately, use `node practitioner/check-wifi.mjs -expire` and then `./scripts/Test-Practitioner090.ps1 -SkipExpiry`. The plan and refund are local simulations. The ChatGPT checks in this script use a simulated response, separate from the [0.85 live provider evidence](PRACTITIONER-085.md).

For an interactive QA check, start `node practitioner/check-wifi.mjs -chat -browser T450H` or substitute `A069`. Have the private portal open. Select **Open Android inbox**, enter the temporary local code promptly and open Riley as soon as the row appears. The automated phone waits 30 seconds for pairing and 30 seconds for the opening receipt. Check the preview, simulate a reply, compare the citations with the report and mark it reviewed. The phone withdraws access. Confirm that the report closes. Do not record the pairing code.

For a separate five-minute test on one phone, use `node practitioner/check-wifi.mjs -expire -single T450H` or substitute `A069`. A single phone checks the on-screen expiry and refusal to reopen the report. The paired run also checks independent deadlines.

### Repeat expiry without USB

The purpose is Android version coverage. Run the same Riley scenario independently on A069 (previously recorded as Android 17) and T450H (Android 15). Each process creates its own temporary inbox, patient and approval. The trials can run separately or overlap. Neither uses USB, Android debugging, billing or AI.

1. Run `node practitioner/check-fern-expiry.mjs A069 5` in an interactive terminal. The last argument is the expected duration in minutes. Match it on the phone. Use 15 or 60 for appointment checks on build 58. One device is sufficient for one run.
2. On the same private Wi-Fi, open **Menu → Fern Practice → Riley Hart** on each phone. Enter each fresh 11-digit code in the corresponding hidden terminal prompt. Do not save the codes.
3. Choose the same scope on both devices. Either Riley’s statement alone or the full comparison is valid for timing. Approve and share each fictional copy. Leave the screens open. Check that Sam opened each report.
4. Each computer process checks its report every quarter second, attempts to reopen the expired copy twice and checks that the phone disconnected. Confirm **Access ended** on each phone separately. The service cannot read the phone screens.

## Limits

These are engineering checks. The [participant record](PRACTITIONER-PILOT.md) stays blank until consenting people complete the tasks without coaching. iPhone evidence, real practitioner verification, hosted access and independent reviews are outstanding. No commercial release decision follows from this run.
