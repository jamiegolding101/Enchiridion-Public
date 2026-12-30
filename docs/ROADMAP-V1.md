# Enchiridion | From 0.32 to 1.0

> Historical document. See [current project status](PROJECT-STATUS.md) for the latest build, test results and open work.

Draft • 21 December 2026 • Proposed milestones, not dates or approval to launch. Versions are checkpoints; use patch releases for defects. Keep the Android patient journal first. Arrange iPhone hardware and a tester now, without holding up Android.

**What counts as finished?** A patient can start without help, protect and recover years of writing, understand a pattern and prepare a useful report without surrendering their phone. A verified practitioner can work with only what the patient approved. The invited pilot is an earlier milestone, not commercial 1.0.

## Starting point

Android has offline Daily entries, reviews from weekly to yearly, calendar, search, milestones, comparisons, Discoveries, optional ChatGPT questions and saved replies, app lock and manual encrypted backup files. These features have different levels of test coverage. A checked file is not proof of recovery on another phone. See [restore evidence](QA-2026-12-21-android-0312.md) and [0.32 evidence](QA-2026-12-21-android-032.md). Do not infer iPhone parity.

**0.32 — Appointment preparation.** A patient chooses the audience, purpose, priorities and any of six numeric trackers. A temporary editable report uses 30 days or compares equal periods around a previous visit within 90 days. Only the edited text goes to Android’s share chooser. This is not secure delivery, an automatic clinical interpretation, a saved report archive or a portal.

## First: make the patient app dependable

| Version | Work remaining | Exit check |
|---|---|---|
| 0.33 | Refine appointment reports. Allow custom dates, all supported tracking categories, patient-selected emphasis by discipline, a short overview, changes, gaps and questions. Support separate local drafts and preview of dated evidence. | Prepare GP and psychologist reports from the same year. Changing one never changes the other. No baseline means no change claim. No private notes in either export. |
| 0.34 | Prove recovery before relying on real data. Handle interrupted, failed and out-of-space writes; guide recovery-key storage. Test real Android picker, device credentials and storage providers. | Recover a fictional journal on a second phone independently with password and recovery key. Compare drafts, settings, summaries and dates. Failed writes cannot appear successful after restart. |
| 0.35 | Finish independent PIN, biometric fallback, configurable inactivity and app-switch locks, recent-app protection and discreet notifications. Reauthenticate for security changes and full export. | Interrupt writing, unlock, reopen and confirm no text was exposed or lost. A new patient can skip recovery setup. |
| 0.36 | Improve first-run guidance, accessible layouts, offline failures and support. Verify actual provider sign-in, preview, cancel, quota exhaustion and deliberate retry with fictional entries. Confirm external testing permissions. | A new Android tester installs unassisted, logs meal and mood, writes offline, reopens, finds a pattern and saves/reopens a real reply. No automatic paid fallback. |
| 0.37 | Run a small invited Android pilot after safety gates. Fix observed friction before adding more controls. | Repeat the first-run journey without coaching; verify an in-place upgrade. Record failures and close all data-loss, access and consent defects. |

### 0.37 follow-up · Invited Android trial remains open

The private development branch uses the owner rehearsal and both phones’ technical checks for the 0.37 merge decision. Keep the independent trial open until a new tester installs without coaching, completes the [fictional tasks](OFFLINE-PILOT.md), and reports any friction. Record the outcome and the retest of any defects in the [0.37 evidence log](QA-ANDROID-037.md). External ChatGPT access remains a separate decision.

## Next: prove the journal’s long-term value

| Version | Work remaining | Exit check |
|---|---|---|
| 0.38 | Improve multi-year analysis across trackers, life events and explicitly selected writing. Lead with compact averages, dates, coverage and exceptions; allow deeper charts and follow-ups. | A planted recurring pattern, missed days, zeroes and counterexamples are explained accurately. Declining more history never sends it. |
| 0.39 | Add configurable review, change and appointment reminders. Separate local drafts, permission for each external analysis and actual delivery. Optional recurring AI permission must be scoped and revocable. | A reminder alone sends nothing. Expired or revoked permission blocks retries. A failed generation preserves the last completed result. |
| 0.40 | Close iPhone gaps against the Android acceptance checklist, including recovery, privacy, reports and AI. Run an invited physical iPhone pilot; keep a separate evidence log. | Repeat the 0.34–0.37 journeys on an iPhone, including a real saved/reopened reply and upgrade. Simulator results alone do not qualify. |
| 0.41 | Add optional encrypted backups to the patient’s own Drive or iCloud after recovery-key verification. Show last successful backup and stale-copy warnings. | Recover on fresh devices without company-held decryption credentials. Test offline, full storage and revoked cloud access. Manual backup remains available. |

## Then: connect patients and practices

**24 December 2026** · [0.80 goals and local billing](PRACTITIONER-080.md) · [0.85 ChatGPT preparation and eight-week report](PRACTITIONER-085.md) · [0.90 Android rehearsal](PRACTITIONER-090.md) · [Participant tasks and 0.99 release review](PRACTITIONER-PILOT.md). Billing remains a local rehearsal by owner choice. Independent review and launch approval are outstanding.

| Version | Work remaining | Exit check |
|---|---|---|
| 0.50 | Build reviewed, password-protected PDF reports with concise findings, graphs and approved measurements. Supply passwords separately. | Inspect the actual PDF, including metadata. Unselected categories, writing and embedded notes are absent. Explain that downloaded copies cannot be recalled. |
| 0.60 | Design and independently review the minimal online service before using real data. Add expiring verified links, consent history, revocation, access logs and configurable alerts. | Wrong recipients, expired links and revoked access fail. Shared clinic email receives administrative notices only; verify the individual separately. |
| 0.70 | Build a practitioner portal, permanent fictional demonstration practice, free account access, invitation and QR pairing. Verify identity, practice and credentials; manually approve the first 100. | Unverified users can explore only fictional patients. Patient confirms the exact recipient. Two practices cannot see each other’s records. |
| 0.80 | Add the AUD 15/month dashboard, approved report comparisons, negotiated goals with review dates and optional progress updates. Test subscriptions in a billing sandbox. | Subscription changes never grant access. Patients can decline or counter-propose. Accepting a goal does not share progress. |
| 0.85 | Add practitioner AI preparation with separate consent, cited evidence, exceptions and reviewed findings. Default approved appointment access ends 48 hours after the visit. | Recheck every enquiry. Cancellation, rescheduling beyond scope, expiry or revocation stops new questions. Patient can see access and AI use. |
| 0.90 | Run a consented end-to-end pilot on both platforms. Complete independent privacy, security, clinical claims and Australian legal reviews, accessibility testing, support and incident response drills. | Practitioners receive the intended report on their own device. Resolve critical and high-risk findings; rehearse recovery, deletion, support and billing disputes. |
| 0.99 | Freeze features. Validate production signing, migrations, store disclosures, provider permissions, pricing, monitoring without journal content and a safe release pause plan. | Signed candidates pass clean install, upgrade, restore, sharing and revocation checks on supported hardware. Obtain Founder approval before publishing or charging. |
| 1.0 | Staged commercial release with support, incident ownership and recovery guidance in place. | Expand only after reviewing real onboarding, recovery, report accuracy and support outcomes. Pause for any credible privacy or data-loss incident. |

**Outside this plan:** live cross-device sync, trusted-contact recovery, public practitioner directory and advanced practice branding. The original [MVP plan](MVP-PLAN.md) describes a pilot target, not a guaranteed launch date.
