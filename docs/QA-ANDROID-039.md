# Android 0.39 (48) verification

23 December 2026 · Private Android development

## Behaviour

**Menu → Journal reminders** keeps the five review schedules and their common local time. There is one independently editable alert each for a change check-in and appointment preparation. An alert opens Milestones or the appointment form through the journal's existing lock flow. There is no automatic draft creation, analysis or sharing. Reminder dates stay on the device and are excluded from journal backups.

Android schedules inexact alarms. Time changes and package replacement reschedule them in local time. A missed one-time alert more than a day old is discarded. These are journal prompts, unsuitable for time-critical alerts.

Each Send covers the current preview, account and chosen model for one attempt. The 15-minute window starts when the preview opens and includes time asleep. The client checks access before each part, after obtaining credentials and before writing the request body. Closing or cancelling invalidates the worker. A completed response to an already submitted request may arrive after the window closes. No recurring AI consent is stored. Withdrawal also disconnects access and removes the archive by design.

## Physical checks

The A069 and T450H upgraded the isolated journal app from 0.38 in place. Install times and checksums for journal, settings, privacy and AI preferences were unchanged. Both reopened the synthetic meal, mood and writing.

On each offline test app the reminders phase exercised cancel, save, stale delivery rejection and disabling the schedules. It then set two short timers using Android AlarmManager. The test inspected the two real generic alerts and invoked their content intents. Milestones and the appointment form opened without changing journal entries or granting consent. Notification permission returned to its original denied state. This short test did not wait through a reboot or a time zone change.

The quota test used a simulated provider and clock. A failed request preserved the previous completed reply. Trying again at the 15-minute boundary made no further provider call. Cancelling a pending request discarded its late response. Withdrawing consent removed credentials and summaries while retaining the journal.

All 21 Node tests and 16 Java suites passed. The signed private tester APK excluded instrumentation. The offline pilot package passed signature, manifest, checksum and ZIP checks. The independent invited trial remains open. No package was distributed.

| Offline phase | Checks and actions on each phone |
| --- | ---: |
| Reminder scheduling and notification routes | 37 |
| Quota, expiry, cancellation and consent | 103 |
| Connection recovery | 72 |
| Year history | 110 |
| Ask My Journal | 83 |
| Discoveries | 61 |
| Insight windows | 65 |
| Manual lock | 22 |
| Appointment reports | 83 |
| Daily reopen | 14 |

To repeat the reminders phase, use the isolated OnboardingQA app with the first-day fixture, no existing reminders and Android notifications allowed for this test only. Run LiveChecks with phase `reminders`, then restore the prior notification permission. The other phases use the same offline build. The owner app uses a separate ID and accepts only the fixed fictional exercise and energy example for the live check.

Both phones also passed 58 annual history checks in the separate offline pilot QA build, with 16 daily reopen checks before and after. Both owner apps upgraded in place from 0.38, reopened earlier fictional replies, retained sign-in, cancelled a preview and loaded the live model list without sending any example text.

## Live confirmation passed

The A069 lost its USB connection during the live phase. The T450H timed out without detecting a new reply. On retry the owner reported tapping Send on both phones. USB disconnected again on the A069 and the T450H archive still contained the three earlier replies. This does not establish whether a request reached the provider.

The owner-only runner now records the archive count before a live check and a flag when a validated fictional request starts. Reopen compares the count and checks the latest fictional label without printing any reply. This allows verification after USB loss. The test metadata contains no account, prompt or response text.

Keep the existing owner036 application ID and signing key. Update the installed app in place. The two current offline instrumentation packages have no launcher entries. Both phones have one Enchiridion launcher after removal of the older builds with Android's keep-data option.

On 23 December 2026 the final retry passed on the A069 and T450H. Both phones retained sign-in and reopened three previous fictional replies before the test. Each cancelled the first preview, loaded the live model list and waited for the owner to send the fictional example. Each saved exactly one new reply. A fresh process on each phone verified the fictional label, nonempty reply, absence of an outgoing prompt field and archive growth from three to four. No personal journal entries were used.

## Follow-up on 23 December 2026

Run `./scripts/Test-AndroidHost.ps1` in PowerShell with Android Studio, SDK 35 and Build Tools 35.0.0. It builds the current sources and synthetic Java tests without a signing key, ADB or a phone. All 17 suites passed. The new [24 reminder checks](../tests/ReminderScheduleChecks.java) exercised repeating schedules across leap day, year end, Sydney’s skipped and repeated hours, and a switch to Perth at the same instant. Actual alarm delivery after a reboot or a time-zone change still needs a separate device check.

The connected A069 reported Owner 0.39 (48). Its owner and both offline QA APKs matched their local files by SHA-256. The owner, private tester and offline trial APKs all passed Android signature verification. The offline trial APK has no internet permission. Its copy in the trial ZIP matched the checked standalone file. No installation, live request or external distribution occurred in this follow-up.

| Local build | SHA-256 |
| --- | --- |
| Owner | `07839A03941D7A43CEF53E699F787660AAD7EC6B148A245F3BAD3FB93F65C2A0` |
| Offline trial | `BF6E0832CBFF0A2B845A8A7F2D72F6282150229AEF869B8AE1D47605DD2D5F2B` |
| Private tester | `0E5979B0770E482FC63A1E866480BA28AA53C2F78BFF633F75E24152ABD90E11` |

The [independent Android trial](QA-ANDROID-037.md#independent-trial-record) remains open. Use only the offline trial kit for that task.
