# Enchiridion 0.85 · Preparing for a visit

24 December 2026 · Android Owner and BackendQA 0.85 (56) · Private fictional trial

## See how the journal becomes a report

On the T450H open **Enchiridion → Menu → Report drafts → Open Fictional · Riley’s eight-week review**. The sample covers 29 October through 23 December. Today was left free. To inspect a daily entry, use the calendar. Compare a Thursday rest day with a Tuesday when exercise was left blank. On Mondays Riley recorded longer sleep and low energy. The report cannot identify those days from the averages alone.

| Daily average | 29 Oct – 25 Nov | 26 Nov – 23 Dec | Change | Logged in each period |
| --- | ---: | ---: | ---: | ---: |
| Sleep | 6 h 15 min | 7 h 15 min | +1 h | 24 of 28 nights |
| Exercise | 15 min | 35 min | +20 min | 24 of 28 days |
| Mood | 2.5 / 5 | 3.5 / 5 | +1 | 28 of 28 days |
| Energy | 4.5 / 10 | 6.5 / 10 | +2 | 28 of 28 days |

The sleep field uses decimal hours. A quarter of an hour is 15 minutes. The earlier exercise total is 360 minutes across 24 recorded days. The later total is 840 over 24 days. A logged zero stays in the denominator. The four missing logs per period are excluded. These observations cannot establish why Riley felt tired.

The saved draft is a snapshot. To recalculate after an edit, open **Menu → Prepare for appointment**. Fill in the practitioner type, purpose and priorities using fictional details. Set **From** to 26 November 2026 and **To** to 23 December 2026. Tick **Compare preceding equal period**, select Sleep, Exercise, Mood and Energy, then **Review report**. This uses the preceding 28 days as the baseline. Choose **Preview dated evidence** to check individual readings without adding them to the report. Keep the original draft for comparison.

The spare-phone setup refused occupied dates, pending drafts and active recovery. It wrote the 56 days and one draft in a single commit. A separate process read every stored sample and rebuilt the report. These are ordinary local journal rows, so they affect insights and can enter a later backup or a whole-journal export. No journal entries were added to the A069.

## Try the connected inbox

1. On this computer start [Fern Wi-Fi](../Start-Fern-WiFi.cmd) and open the [Android inbox](http://127.0.0.1:49770/). Keep the window open. The trial lasts 12 minutes. Use the same private Wi-Fi on the computer and phone.
2. On Android open **Menu → Fern Practice → Riley Hart · Eight weeks**. Type the 11 digits in the inbox, including any leading zero. Keep this phone screen open. The computer can also pair a second phone with a different example.
3. The practitioner can use **Connect ChatGPT → Continue to sign in** before the patient shares a copy. Check the practitioner’s account and usage settings. Signing in loads available models. The trial uses the practitioner’s ChatGPT plan or credits, with no API key fallback. No Stripe connection is involved.
4. On the phone check the recipient and **Include both four-week summaries**, then approve the preview and share. The example is reconstructed from fixed sample days using the Android report calculation. The computer accepts only the exact fictional copies. It cannot read edited drafts, private notes or arbitrary journal records.
5. Open Riley’s report on the computer. On the phone check the opening receipt and the exact fictional details under **ChatGPT appointment brief**. Choose **Allow ChatGPT for this visit**. The report, offline preparation, goal progress and billing choices cannot enable this permission.
6. On the computer select a model and **Preview request**. Source [1] is the statement. Source [2] is present only if the phone included the figures. Check the prompt, account and model before selecting **Send to ChatGPT**. A preview expires after one minute or when the visit changes. A new send requires another preview.
7. Compare every figure with **Check the numbered sources**. The application checks citation labels, not the accuracy of a model’s interpretation. Mark the draft reviewed only after checking. The phone sees activity and review status. It receives no model text or credentials.
8. Try **Stop ChatGPT access** on the phone. The report remains available and the brief closes. Revoking the report, leaving the phone screen, cancelling or moving the visit ends the invitation. A request already sent cannot be recalled. Close the local session with **End trial**.

The earlier of the report deadline and 48 hours after the visit limits preparation. This rehearsal treats approval as the visit time and uses a five-minute report window. It does not test a real two-day appointment. Browser polling clears withdrawn material. Hiding the tab clears the open report.

## Where the data goes

Squarespace Pages (private link omitted) → **Not Linked → Practitioner portal** contains a static walkthrough. Select **Riley Hart** for the comparison, or **Maya Chen → AI prep** for simulated permission, preview and review. Reload to reset the choices. The page is disabled and the site is contributor-only. The older dashboard preview is separate.

The actual inbox runs on the Windows computer. Only the account connection and confirmed ChatGPT requests use the provider. Tokens stay in process memory. A local host ID, issued client ID and hashed account subject are retained under `%LOCALAPPDATA%\Enchiridion\FernPractice` for the next sign-in. Disconnect clears the local session. Provider permissions and plan limits are managed separately. Temporary trial storage is removed on normal shutdown. Do not use real patient data. Practitioner verification is simulated.

## Evidence and repeatable checks

- Updated Owner and BackendQA in place on both models. Original installation times stayed unchanged and installed APK hashes matched. The owner APK check passed in pilot mode and correctly failed in release mode.
- Reopened the T450H journal and verified 56 matching days, four metrics, no unreadable records and a matching draft without the daily writing.
- Both QA phones paired over Wi-Fi. A069 used Maya’s week and T450H used Riley’s eight weeks. Both matched the computer’s independent expected reports. A simulated ChatGPT stream exercised the real request builder, parser, citations, review action and withdrawals. The previous copies were unavailable afterwards.
- The two-phone regression with Maya and Noah passed the negotiated goal, progress, earlier comparison and offline preparation checks. Cancellation and rescheduling both ended access. The plan change was local.
- Saved the 0.85 block in Squarespace and reopened it. Checked Riley’s desktop and mobile figures and Maya’s permission, source preview and simulated draft. The page remained disabled.
- The Android host and Node suites passed. These include origin and identity checks, one-use previews, statement-only reports, expiry, stale revisions, cancellation, invalid replies, late replies and the inbox controls.

## Live ChatGPT evidence · 24 December 2026

The first launch stopped before either request when the A069 connection failed. A fresh practitioner sign-in succeeded. With both phones connected, the runner tested each phone in sequence over Wi-Fi. Both received a cited reply on the practitioner computer. Both QA phones confirmed the review action, stopped ChatGPT access and withdrew the report. The computer refused another preview after ChatGPT withdrawal and refused the old copy after report withdrawal.

The T450H used Riley’s fixed eight-week comparison. The live draft from `gpt-6.3-astra` cited the statement and all four earlier and recent averages. The figures and coverage matched the table above. It distinguished a period average from an individual morning and asked about the difference between tired and rested mornings. The A069 used Maya’s fictional seven-day example. The runner checked its citations and access changes and kept no copy of Maya’s answer. Review clicks were automated. These tests establish the workflow, not clinical validation.

The owner requested a copy of Riley’s example. With the explicit `-show-riley` test option, the runner wrote just that fictional draft and the approved sources under the ignored `build/practitioner` folder. The display copy keeps the reply verbatim and adds a table from the approved summary. Neither file was published to Squarespace. The normal inbox and default live test do not export replies.

Run local checks from the project root.

```powershell
./scripts/Test-AndroidHost.ps1
node --test --test-isolation=none practitioner/*.test.mjs backend/sharing.test.mjs backend/accounts.test.mjs tests/chatgpt-plan.test.mjs
node practitioner/check-wifi.mjs -chat
node practitioner/check-wifi.mjs -goals
```

**Repeat a live test.** With both QA phones available over USB and the same Wi-Fi, close any other Fern trial. Run [Test-Fern-ChatGPT.cmd](../Test-Fern-ChatGPT.cmd). Open the printed local link on this computer. Signing in starts two fictional requests using the first listed model. The runner prints pass or failure status without prompt text, model replies or credentials.

For a live trial that also saves the requested fictional example, run `node practitioner/check-wifi.mjs -live -show-riley` instead. The sign-in screen identifies the extra copy. Run `node practitioner/riley-example.mjs FILENAME` with the printed Riley text filename alone to make a printable HTML copy alongside it. This last step is local and never sends another request.

See the [local client guidance](https://developers.openai.com/siwc/token-sharing-open-source) and [client registration process](https://developers.openai.com/siwc/request-client-id). External practitioner eligibility, production hosting, independent review, the combined pilot and launch approval remain open. The AUD $15 subscription continues to run locally.
