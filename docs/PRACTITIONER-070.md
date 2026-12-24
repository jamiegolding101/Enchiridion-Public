# Enchiridion practitioner portal · 0.70 demonstration

Historical 0.70 record. The disabled Squarespace preview and current Android Wi-Fi trial now use [the 0.80 walkthrough](PRACTITIONER-080.md). The original USB steps below still apply to the separate test app.

## Share directly from Enchiridion over Wi-Fi

Use Enchiridion **Owner 0.70 (53)** on either phone. You can disconnect USB. The Windows computer runs the practitioner inbox for 12 minutes. Both devices need the same private Wi-Fi network, with communication between devices enabled. There is no public server, mobile data relay or wireless debugging requirement.

1. On this computer, double-click [Start-Fern-WiFi.cmd](../Start-Fern-WiFi.cmd). Keep that window open. Use [Open Android inbox](http://127.0.0.1:49770/) in Chrome or the same button on the private Squarespace preview.
2. Open the existing Enchiridion app, unlock it normally and choose **Menu → Fern Practice**. Choose **Maya Chen · Sleep** or **Noah Bell · Walking**. The older **Sharing demo** remains a separate on-phone rehearsal.
3. Enter all 11 digits shown on that phone into the computer inbox, including leading zeros. Choose **Pair with Fern Practice** within two minutes. Each phone gets its own code. Keep the paired browser tab and phone screen open.
4. On the phone, review Sam Reed at Fern Practice and the exact copy. The default contains only the fictional statement. Optionally tick **Include the seven-day summary**. Check the approval box and tap **Share with Fern Practice**. Changing the summary selection clears approval.
5. On the computer, select the name under **Shared reports**. Compare the two copies. The phone should show that Sam opened it. To try both at once, use **Pair another phone**, pick the other patient on the second phone and enter its code.
6. On the phone, check **End Sam’s access to this report** and tap **Withdraw access**. The copy should close and disappear on the computer. Select **Choose another example** for another round. Each approval lasts up to five minutes. Leaving the screen also disconnects the phone. The computer ends access when it detects disconnection. During an interruption, check the inbox and use **End trial** if unsure.
7. Choose **End trial** on the computer to close both connections. If you lose the paired tab or exhaust five pairing attempts, stop the launcher with Ctrl+C or wait for expiry, then restart it. Reload the inbox when switching between Wi-Fi and USB.

**What stays private** · This screen uses two fixed examples. It has no path for drafts, notes, free text or PDFs. The ordinary journal and its sharing options remain separate. The sample appointments on the Squarespace page stay static. Only the linked computer inbox shows incoming reports. A recipient can keep a copy they have already seen.

### How Wi-Fi works

- The [Android screen](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev/FernWifiActivity.java) and [Wi-Fi connection](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev/FernWifi.java) are available in the Owner and BackendQA builds. A private Android activity displays one code and listens briefly on the current Wi-Fi address. Three digits identify the phone on this subnet. Eight random digits are checked over TLS. Only the paired computer certificate is trusted for this connection.
- [The computer](../practitioner/wireless.mjs) makes one outbound connection to the phone on port 49771. The browser interface stays on the computer at 127.0.0.1 port 49770. Neither a firewall exception nor a public address is needed here. This build expects one private IPv4 /24 Wi-Fi network, such as the network tested on these two phones. Guest networks that isolate devices will not work.
- [The certificate helper](../practitioner/Fern-Certificate.ps1) keeps this Windows user's private key under local application data protected by Windows. Only the public certificate goes into the APK. The identity lasts one year. Moving the inbox to another computer or replacing that identity requires rebuilding and updating the phones with the matching public certificate. Use Node 24 and PowerShell 7 on the same Windows account as the build.
- To rebuild, run `./scripts/Build-Android.ps1 -OwnerPilot` for the installed app or `./scripts/Build-Android.ps1 -BackendQA` for the isolated checks. The owner app contains no automated Wi-Fi test controller. On the two updated test packages run `node practitioner/check-wifi.mjs`, then repeat with `-short` and `-close`. These tests use Android instrumentation to operate the fictional screens and read their temporary test codes. They reject USB forwarding and check the reports through the computer inbox over Wi-Fi.

## Earlier USB trial for separate test apps

Use the two fictional patients only. The computer runs Fern Practice for up to 12 minutes. Start a fresh trial for another round. The ordinary Enchiridion journal stays separate.

1. Connect the test phones by USB and unlock them. On this computer double-click [Start-Fern-Trial.cmd](../Start-Fern-Trial.cmd). Press **B** for both phones, **M** for Maya Chen on A069 or **T** for Noah Bell on T450H. Leave the window open and keep the phones connected.
2. Open [the Android inbox on this computer](http://127.0.0.1:49770/) in Chrome. You can also use **Open Android inbox** in the Squarespace preview described below. Wait until you see the pairing screen on the phone. Enter its eight digits on the computer and choose **Pair with Fern Practice**. Both phones show the same one-use code. Keep the paired tab open. The inbox starts empty.
3. On A069, tick **Include the seven-day summary**. Check Maya's exact words and the average of 7 hours over six logged nights. Check the recipient, Sam Reed at Fern Practice. Tick the approval box and choose **Share with Fern Practice**. Changing the selection clears the approval.
4. On T450H, leave the summary off and share only Noah's statement about walks by the river. In a separate trial, include the summary to check that 20 minutes over five logged days arrives. One day had a recorded zero. Two days had no log.
5. In the computer inbox, select a name. Compare the report with the preview on that phone. The receipt on the phone should say Sam opened the report. Listing the names alone should leave the receipt waiting.
6. On one phone, tick **End Sam’s access to this report** and tap **Withdraw access**. Watch the selected report close and the name disappear on the next inbox refresh. The other active copy should remain. Try letting it expire. Each copy lasts up to five minutes or until the trial closes, whichever comes first.
7. Choose **End trial** on the computer and confirm. Alternatively finish on all participating phones. Wait for the trial window to report cleanup before unplugging the phones. A new run starts with a fresh code and an empty inbox.

If the page cannot connect, check the launcher window and USB connection. Open the link on the computer running the trial. If you reload the paired tab or enter an incorrect code five times, finish on the phones and start again. Switching tabs closes the open report. Select the name again to recheck permission. Ending access cannot recall a copy already saved.

## What the connection does

[The trial launcher](../practitioner/trial.mjs) checks the installed Android test package against the build. It installs or updates it in place only if needed, then opens [the trial screen](../qa/java/au/equinoxsolstice/enchiridion/dev/FernTrialActivity.java) without adding a launcher icon. [The phone](../qa/java/au/equinoxsolstice/enchiridion/dev/FernTrial.java) calculates the same report format as the appointment screen using only fixed examples in memory. It does not read a journal, PDF or draft. The server accepts only the exact short or long example for that patient.

Each phone talks over USB using HTTPS and a certificate created for that run. [The inbox](../practitioner/service.mjs) listens on this computer only, at HTTP loopback address `127.0.0.1:49770`. The pairing code is for this fictional trial. Sam's identity and practice membership are simulated. The browser keeps its session in the open tab. Closing the trial removes its temporary encrypted database and USB routes during normal shutdown.

## Find the Squarespace preview

Open Squarespace Pages (private link omitted) as a site contributor. Under **Not Linked**, choose **Practitioner portal**, then the preview triangle. The page is disabled, with its own header and footer. The older **Practitioner dashboard preview** is separate. A fresh visit to the preview URL may return to the administrative dashboard.

The **Open Android inbox** button opens a separate tab. Only the local address is in the link. The Android reports, pairing code and invitations stay out of Squarespace. All appointments on the Squarespace page itself are static examples, including closed panels. They do not change with the phones. **Do not use real information anywhere in this trial.**

## Explore the static examples

1. Open **Maya Chen → Shared report**. Ask what Maya wants to discuss. Check the six logged nights, the Saturday gap and the two morning notes.
2. Open **Compare two visits**. Ask what the second report adds and whether either week has gaps. The first average covers five nights, the second six. A 30-minute difference in recorded sleep does not explain how Maya felt.
3. Switch the dashboard preview off under **Practice plans**. Maya's individual report remains visible. Turn it on again to try **Goals**. Accept the first goal and opt in to progress, then suggest a change and confirm Sam agrees. The revised goal has a separate, initially unchecked permission.
4. In **AI prep**, read the permission first. Opt in to view a written example. Check it against the dates and mark it reviewed. In **Access**, try withdrawal, expiry, cancellation and rescheduling. The brief and report should disappear. The earlier viewing event should remain while replaying these scenarios. **Active** replays the original example.
5. Select **Noah Bell**. Check the intended individual, practice, exact statement and deadline. Try approval, another practice and an unverified recipient. Only the matched case with approval displays Sam’s copy. The sample QR code encodes only the text `ENCHIRIDION DEMO`. It cannot pair devices.
6. Open **Alex Rivera**. Discuss what happens when an invitation ends and why a saved copy cannot be recalled.

Selections are temporary. Scenarios can be revisited in the same page session. Reopen the page for a fresh demonstration. There is no durable consent record, payment, calendar change or AI request.

## Build and repeat the checks

Use Node 24 at the repository root. The first two commands need no phones. The others use Android Studio's Java tools, Android platform tools and both authorised test phones. Append `A069` or `T450H` to either trial command for a single device.

```powershell
node practitioner/build.mjs
node --test --test-isolation=none practitioner/portal.test.mjs practitioner/inbox.test.mjs practitioner/service.test.mjs practitioner/practices.test.mjs backend/sharing.test.mjs backend/accounts.test.mjs practitioner/wireless.test.mjs
./scripts/Build-Android.ps1 -BackendQA
node practitioner/trial.mjs --check
node practitioner/trial.mjs --check --question-only
```

Edit [the content](../practitioner/portal.html), [layout](../practitioner/portal.css), [landscape](../practitioner/valley.svg) or [sample QR](../practitioner/sample-qr.svg), then rebuild. The build makes a standalone `build/practitioner/index.html` and a fragment in `build/practitioner/squarespace.txt`. Open the first locally. To refresh the draft, replace the single HTML Code block with the fragment, keep Display Source Code off and choose **Save**. Check both preview sizes. The first three CSS rules apply only to the Squarespace section containing this block. The choices rely on browser support for CSS :has() and container queries.

## Evidence and limits

### Wireless · 24 December 2026

A069 and T450H both updated in place from Owner 0.50 (50) to Owner 0.70 (53). Both installed APKs matched SHA-256 `0350497AC513A7E4322FD591CCA9AFE4B58D41A8ADE0F103120CD3C52E6970CC`. Both original installation times were unchanged. The signed app retained its existing launcher and permissions. The private Fern screen is not exported to other apps. No personal journal was opened for testing.

The same Wi-Fi screen and public computer certificate were tested on both physical phones in BackendQA 0.70 (53). Three two-phone runs opened the menu, paired on Wi-Fi, exercised summary selection and approval, compared delivered copies and confirmed viewing on the phone. Full summaries, statement-only copies, withdrawal and leaving the screen all passed. Old opens were denied in every run. No reverse USB routes were present. The automated test controller used a cable to drive these checks. A person using the Owner app with cables physically unplugged remains a separate usability check. All 19 Android host suites passed.

### Earlier USB run

On 24 December 2026, A069 and T450H both ran BackendQA 0.70 (52). Both retained the original installation times and no launcher icon was added. The test APK SHA-256 was `F7991622159080589C5CE78699FC494A1B86E3681229A4949B9B769D0FA8872A`.

Each automated run exercised Android approval controls on both phones. A test client used the inbox HTTP interface to pair and read the copies. Both questions and both seven-day reports matched exactly. Each phone recorded the opening and withdrew access. Old reports were refused, the inbox emptied and the temporary database and USB routes were removed. The test client did not drive a signed-in browser or substitute for a human pilot.

All 32 local tests in the command above passed. They cover the page, pairing, Wi-Fi addresses and sessions, copy restrictions, expiry, withdrawal, access across fictional practices and the existing account and sharing services. Two run the inbox event handlers against an in-memory page, including a delayed reply after the tab is hidden. This is development evidence only.

The original examples were checked in Chrome desktop and simulated mobile previews. The saved Android inbox button and its local address were checked again after exiting the Squarespace editor. No independent tester took part.

## Remaining work through launch

| Milestone | Evidence still needed |
| --- | --- |
| 0.70 | Separate authenticated hosting, real individual and practice checks, manual review of the first 100 applications and end-to-end invitation and QR pairing with patient confirmation. Keep live records and invitations out of Squarespace. |
| 0.80 | Test AUD $15 per month in a billing sandbox, including cancellations and refunds. Verify the plan cannot grant report access. Test goal versions, agreement, review dates and independent progress permissions across devices. |
| 0.85 | Confirm provider permissions. Enforce scope and time on every enquiry, including the earlier of the report expiry and appointment limit. Test withdrawal, cancellation, rescheduling and a patient-visible history of prior use. |
| 0.90 | Run a consented pilot on supported devices using fictional material. Observe both roles without coaching. Record outcome, first hesitation, time and support needed. Stop for unintended access, missing work or confusion over sharing. |
| 0.99 | Complete independent security, privacy, legal and claims reviews, accessibility and incident drills, signing, upgrades, recovery, support and billing checks. Record unresolved findings and release decisions. |
| 1.0 | Review pilot results and costs with the founder. Obtain the launch decision before a staged rollout or charging anyone. |

### Pilot record for each future session

Use an anonymous session code. Record the platform and version, role, task, result without coaching, first hesitation, support minutes and any retest. Keep personal stories and identifiers out of the record. Ask practitioners what the comparison adds to the first report and whether they would arrange a trial at the proposed price. Keep willingness to trial separate from payment.
