# Enchiridion 0.95 (63) · Private release review

**Hold commercial distribution.** Both Android bundles passed local package validation. Neither has a production signature. The earlier [0.94 evidence](PLAY-RELEASE-094.md) and the [full roadmap](ROADMAP-099.md) identify remaining work. The personal owner installation was left on 0.94.

## Patient control

Android now shows **PDF access** in the report editor and, during the five-minute read window, in Menu. Select **Stop access** to block new reads of the last protected attachment. The countdown does not confirm delivery. Previously opened streams may finish. Saved files and received copies cannot be recalled. This control does not affect a separate practice account.

On iPhone the source now offers **Show on this phone** and **Share PDF** for appointment reports and saved summaries. Sharing requires a matching password and a separate consent choice. Only the protected file is offered to the share sheet after PDFKit checks that it opens with the password and has the expected page count. The [Apple password options](https://developer.apple.com/documentation/pdfkit/pdfdocumentwriteoption/userpasswordoption) are used for both user and owner passwords. The Android access timer does not apply to this iPhone transfer. These changes await an Apple build and independent reader checks.

## Evidence

- A069 and T450H each passed six phases in the isolated offline QA app with fictional records. Appointment tests covered 113 checks and actions per phone, including opening the encrypted stream, stopping access and verifying the same attachment could no longer be opened. PDF, sharing demo, review flow, recent summaries and manual lock also passed. No external recipient was contacted.
- The commercial preview passed bytecode and asset inspection without the trial components. The separate trial build retains Fern and the local demo for rehearsal.
- Fourteen iPhone app sources and two Swift test files passed syntax parsing. Project membership and four mocked export checks passed. The new [PDF tests](../tests/ios-pdf/ProtectedReportTests.swift) and [UI flow](../tests/ios-ui/JournalFlowTests.swift) need Xcode. No Apple binary was compiled.
- The operator and support details are entered in local review drafts, excluded from Git. Check the actual publisher identity against the developer account and verify the mailbox. The proposed privacy page is unpublished. Check the [Google Play user data policy](https://support.google.com/googleplay/android-developer/answer/10144311) and verify the final public URL signed out before configuring the listing and app.
- Production practitioner identity, hosting, real subscription handling, external ChatGPT eligibility, independent participant testing, privacy and security review and final signing remain outstanding. No billing, store submission or release was performed.

## Local artifacts

| Unsigned Android bundle | SHA-256 |
| --- | --- |
| [Commercial preview](../build/CommercialPreview-Enchiridion-0.95-63-UNSIGNED.aab) | 718A46F04467F30B2493964893D74E7636FBCC241A4C94DF34A06CCE8FFE26A4 |
| [Practice rehearsal](../build/Enchiridion-0.95-63-UNSIGNED.aab) | D38AFB36E39E55A30730F5EE066AB726F2DA248D8E316A32CE1BD3660311B4EB |
