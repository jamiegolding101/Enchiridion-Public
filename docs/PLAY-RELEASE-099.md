# Commercial release review · Historical build 67

[Current project status](PROJECT-STATUS.md) · [Android build 108](TESTING.md)

**Production release remains on hold.** [Build 108](TESTING.md) is a separate Android test prerelease. Build 67 was an unsigned Android review candidate. The 0.96 recovery work, 0.97 practitioner work and 0.98 iPhone work are development milestones. Only 0.96 and 0.99 were packaged in this round. Production approvals remain open on the [roadmap](ROADMAP-099.md).

## Changes since 0.95

- **0.96 · Moving a journal.** Backup & recovery identifies the owner installation, explains safe transfer and compares records without displaying their contents. Counts distinguish identical, file-only, phone-only and changed records. A pending draft and its saved entry count separately. Settings and summary conflicts are checked independently. A conflict still stops restore.
- **0.97 · Practitioner access.** The local owner can reinstate a suspended practitioner using a replacement password code. The old password stays disabled throughout. A browser refresh at session expiry is requested in addition to server-side expiry. Already displayed pages and transferred reports cannot be recalled. See the [owner guide](PRACTITIONER-HUB-092.md).
- **0.98 · iPhone privacy.** Optional device authentication, manual lock, a background cover for open sheets and a Face ID purpose check are present in source. Follow the [Apple test plan](QA-IPHONE-040.md) on a Mac and physical device. No Apple build or clinical use is approved.
- **0.99 · Android release review.** Both bundles passed packaging checks. A development-signed test APK made from the commercial preview passed signature verification and reported the expected production package and target API 36. It was not installed as an owner update.

## Local evidence

| Check | Result and limitation |
| --- | --- |
| Android host | 20 suites passed, including synthetic backup comparison, conflict protection and rollback. |
| T450H offline test application, 0.96 | Backup screen, export and integrity, restore return and lock checks passed. The screen suite performed 91 checks and actions. |
| T450H offline upgrade to 0.99 | Wrote fictional data on 0.96. Verified it after updating the same QA package to 0.99. Eight phases passed, covering writing, retry, appointment, PDF, demo sharing, manual lock, review flow and recent summaries. |
| Node | 92 tests passed. Includes replacement of suspended credentials and session expiry behaviour. |
| iPhone | 15 app source files and two test files passed syntax parsing. The project lists the sources and Face ID purpose. Four mocked export tests passed. No Xcode, runtime or biometric evidence. |
| Personal phone | The separate owner package has its own app ID and storage. The requested owner target is 0.95. The engineering results above do not establish a personal update. |

## Local Android artifacts

| File | SHA-256 |
| --- | --- |
| Commercial preview · `CommercialPreview-Enchiridion-0.99-67-UNSIGNED.aab` | 9E7095F86C937B5D4CE9AE033DE789A0B689FDD92A0F7FA60B1A6A4CCCF1CFB9 |
| Fictional practice rehearsal · `Enchiridion-0.99-67-UNSIGNED.aab` | 481443ED91C2DBEC5A45E63278D7D363690EF9CB190672B55EE32496BA664ED5 |

Run Build-Android.ps1 with -CommercialPreview for the patient build, -PlayCandidate for the practice rehearsal or -PlayQA for the separate offline companion. The local files are excluded from Git. Keep practice trials out of store submissions.

## Conditions for a staged 1.0

1. Confirm production practitioner identity, independent account isolation, hosting, backups, revocation, billing and support ownership. Complete the provider access and payment checks on the [full roadmap](ROADMAP-099.md).
2. Verify restoration on a clean destination, scheduled rotations, accessibility, external ChatGPT eligibility and real consented patient and practitioner trials. Complete iPhone testing separately. Record anonymised outcomes only.
3. Complete independent security, clinical claims, privacy and Australian compliance reviews. Match the operator to the store account. Verify the mailbox and approved public policy page. Local draft contact details are kept outside Git.
4. Verify upload-key custody, signed distribution, final upgrade and recovery on supported devices. Secure owner approval before any staged release or charge.
5. If a tester reports data loss or unintended access, pause expansion. Preserve the installation, stop affected sharing, restrict access and contact the incident owner without sending journal text. Reproduce with fictional records. Resume only after review, verified recovery and owner approval.
