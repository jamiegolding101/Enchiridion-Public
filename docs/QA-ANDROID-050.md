# Android 0.50 · Password-protected reports

This development branch keeps the installed Owner build and the 0.41 daily Drive trial separate.

## Try a fictional report

1. Open a practitioner report or saved draft and review the text. Remove anything that should stay private.
2. Tap **Save password-protected PDF**. **Choose app** still sends plain text.
3. Enter the same new password twice. Use 12–100 printable ASCII characters with at least 12 characters after trimming outside spaces. This restriction is intended to avoid password input differences between readers.
4. Choose a new file in the Android picker. Wait for confirmation, then open it in the intended reader. Keep the password separately. A recipient who can open it can also copy it. Sharing a file cannot be undone by deleting the draft.

## Follow the code

- `JournalActivity.reportEditor` takes a snapshot of the edited field. The PDF path never reads the original draft title or retrieves additional entries. The password dialog uses the journal's protected window and disables saving its input in Android view state.
- `ReportPdf.pages` draws complete lines on A4 pages in memory. `ReportPdf.create` uses [PDFBox for Android](https://github.com/TomRoush/PdfBox-Android) for PDF password protection. It requires a password, checks the page count and tests reopening before launching the picker. Losing the process during selection requires a new export.
- `ReportPdf.save` writes encrypted bytes and reads the selected document back. This checks the provider's local result. It cannot confirm a cloud transfer. There is no plaintext fallback.
- The direct SDK scripts fetch the pinned PDFBox Android archive from Maven Central and verify its SHA-256 before use. Gradle declares the same version. Both builds use the standard password handler without certificate signing.

## 23 December 2026 results

A069 and T450H passed the dedicated PDF editor and generation checks. The password mismatch stayed on the form and cancellation cleared the password. Poppler rejected a wrong password for all four exports and reported PDF 1.7, A4 and AES-256. The one-page files showed only the edited sentence. The 52 numbered entries continued across two pages without a missing line on either phone. Android font metrics gave different page breaks. The 18 host suites and signed private tester build passed. The Owner apps remain on the corrected 0.41 build.

The unrelated 0.41 schedule trial began around 23:40 AEDT on both phones. Both first copies were verified with Google Drive as the provider. Job 4101 was left waiting without a forced run. A natural second write still needs verification on 24 December.

## Repeat the isolated device checks

Build with `./scripts/Build-Android.ps1 -PdfQA`. Install the resulting APK in `build/android-pdfqa`. The package has no launcher or internet permission. Run the following for each test phone.

```powershell
adb -s SERIAL shell am instrument -w -e phase pdf au.equinoxsolstice.enchiridion.pdf.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks
```

The editor test substitutes a private provider for the system save picker. The generated one-page edit is in the sandbox cache. The separate two-page fixture is stored as `files/fixture.pdf`. Its public test password is `Fictional PDF check`. Never use that password for personal documents.

Before wider distribution, check the actual Save dialog and cancellation with local and cloud destinations, long reports and multilingual layouts, reader compatibility, dependency updates and required third-party notices.
