# Enchiridion 0.80 · Fern Practice

24 December 2026 · Private development · Android Owner and BackendQA 0.80 (55)

## Try a connected appointment

1. On the Windows computer, double-click [Start-Fern-WiFi.cmd](../Start-Fern-WiFi.cmd). Leave the window open. Open the [Android inbox](http://127.0.0.1:49770/) on this computer. Both devices need the same private Wi-Fi. See the [connection requirements](PRACTITIONER-070.md#how-wi-fi-works).
2. On the phone, open **Enchiridion → Menu → Fern Practice**. Choose Maya or Noah. Type the 11 digits into the computer inbox, including any leading zero. Keep the phone screen open. Pairing alone shows no report.
3. Review Sam Reed at Fern Practice on the phone. Select the seven-day summary if you want to compare weeks, then approve and share. Open the patient’s name on the computer. The phone shows the opening receipt. A statement alone has no measurements.
4. On the computer, select **Try AUD $15/month** under **Practice plan**. This is a local simulation. No billing provider, card, email address or payment is involved. Try **Cancel renewal** to keep the dashboard through the displayed date. Simulated refund or failed payment returns the practice to Free immediately. The individual report remains available until the patient’s own deadline.
5. Choose **Propose goal**. On the phone, accept, decline or suggest twice this week. The practitioner must separately agree to a change. Compare the version and review date on both devices. The review date is seven days later. This trial ends before then and saves no ongoing goal.
6. The phone can share one fictional completion and stop sharing it. A new proposal clears that permission. The previous week’s average and coverage require a different choice on the phone. Try **Share earlier summary for comparison** and **Stop the comparison**. A refund or failed payment clears both permissions. Rejoining the dashboard cannot restore them.
7. On the phone, choose **Allow preparation for this visit**. On the computer, choose **What matters to them?** or **What’s missing?** and check the draft against the report. Mark it reviewed. Each new request starts unreviewed. The phone shows the total and up to five recent requests with times. Withdraw preparation permission. The brief should close while the report stays available.
8. On the phone, withdraw report access, cancel the fictional visit or move it. Each ends this invitation. Check that the report disappears on the computer. Repeat with **Pair another phone** using the other example. Finish with **End trial**.

The computer trial lasts up to 12 minutes. Each report lasts up to five minutes. Closing a phone screen disconnects that example. The browser polls for changes and closes the visible copy when the tab is hidden. Previously seen information cannot be recalled. Use the two samples only. The temporary trial database is removed during normal shutdown. The last confirmed preparation activity stays on the closing phone screen until you leave it.

## Try the Squarespace page on its own

In Squarespace Pages (private link omitted), choose **Not Linked → Practitioner portal**. The site is private and the page is disabled. The older Practitioner dashboard preview is a different page.

**Practice plan** starts on Free. Try Subscribed, Renewal cancelled, Payment failed and Refunded. Open Maya’s **Compare two visits** and tick her separate approval. Try **Goals → Suggest a change** and confirm Sam agrees. Progress is a separate choice. **Try both roles** contains a short rehearsal.

The page is a static illustration. All examples are embedded in the page, including closed panels. Switching scenarios can redisplay previous choices. Reload for a fresh demonstration. The written AI example includes details from the fictional chart and notes that do not appear in the phone summary. **Open Android inbox** goes to this computer only. No reports, codes or permissions are transferred to Squarespace.

## What runs locally

- [Plan simulation](../backend/fern-plan.mjs) stores a practice plan separately from report permissions. Calendar month calculations use UTC. One rehearsal subscription covers the fictional Fern dashboard. The cancellation, refund and failure policies are examples for testing. No automatic renewal, provider account changes, receipts or tax collection occur.
- [Access checks](../backend/sharing.mjs) verify the role, current individual, practice, live invitation and expiry before [visit actions](../backend/fern-visit.mjs). Sam must first open the copy. Current revisions prevent replaying earlier approvals for changed goals. A patient can still withdraw while another action is in flight.
- **0.85 experiment** · A small [offline classifier](../backend/fern-preparation.mjs) uses word counts from eight invented examples to select one of two written discussion questions, with a neutral fallback. It receives only the approved statement. The other request copies the approved period, average and coverage directly. It cannot infer daily exceptions from averages. The model has no clinical validation or external connection. This trial treats sharing time as the appointment time. The earlier of report expiry and 48 hours after that appointment applies. Moving the visit always requires fresh approval. There is no calendar integration.
- **Scope** · Trial data is temporary. The app's journal, ordinary AI summaries, drafts, PDFs and Daily layout are unchanged by this work. Real identity checks, durable patient audit history, production hosting, approved provider access and a consented independent pilot remain outstanding.

## Verification record

- Both A069 and T450H updated in place from Owner 0.70 (53) to 0.80 (55). Original installation times stayed unchanged. Both installed Owner packages matched SHA-256 `4EFDD6D27EEE3E8524E80A7EDC307740F6514184161A05841CDD90FE8BDA1784`. Owner journals were not opened. In-place installation does not establish a recovery or journal migration result.
- Both isolated BackendQA 0.80 (55) packages matched `033C45BC58FAEEFE1A342A9F6638DDFBEE46B8D65E6593D1978FAEA1ADBE67F9`. The ordinary, short, close and goals modes passed on both phones. The first attempt to run an ordinary check while the previous trial still held the port failed to start. It passed alone after the port was free. Run one mode at a time.
- The goals run used two physical Android screens driven by test instrumentation over USB. Pairing and report traffic went over Wi-Fi. A local HTTP client played Sam. Maya countered and Sam agreed. Noah accepted the original proposal. The client observed progress, comparisons, a suggested question and report coverage. Both devices saw preparation use, stopped sharing and ended access through cancellation or rescheduling. Earlier report identifiers were refused.
- All 40 listed Node tests and 19 Android host suites passed. Browser event handlers were exercised using an in-memory page. The actual saved Squarespace desktop and mobile previews were inspected in Chrome. Reopening the page confirmed the Free default, version, link and disabled state.
- [APK inspection](../scripts/Check-PractitionerBuild.ps1) passed for private Owner use. Release mode rejected it for missing production identity and signer, development signing, pilot ID, instrumentation and demo features. It cannot be used for commercial release.

## Repeat the checks

Use Node 24 and PowerShell 7 on the original build computer. The device runs require both updated BackendQA packages. The last command is a negative test and should refuse this owner build.

```powershell
node practitioner/build.mjs
node --test --test-isolation=none practitioner/*.test.mjs backend/sharing.test.mjs backend/accounts.test.mjs
./scripts/Test-AndroidHost.ps1
./scripts/Build-Android.ps1 -BackendQA
./scripts/Build-Android.ps1 -OwnerPilot
node practitioner/check-wifi.mjs -goals
node practitioner/check-wifi.mjs
node practitioner/check-wifi.mjs -short
node practitioner/check-wifi.mjs -close
./scripts/Check-PractitionerBuild.ps1 -Apk build/android-owner036/enchiridion-owner036.apk
./scripts/Check-PractitionerBuild.ps1 -Apk build/android-owner036/enchiridion-owner036.apk -ReleaseCandidate
```

For a future production candidate, provide the independently verified application ID and signing certificate fingerprint to the script using `-ExpectedPackage` and `-ExpectedSignerSha256`. The script covers only selected packaging checks. See the [combined pilot plan and launch review](PRACTITIONER-PILOT.md) for the remaining evidence.
