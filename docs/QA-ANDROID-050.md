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

## Real file picker and reader trial · 23–24 December 2026 AEDT

Both A069 (Android 17) and T450H (Android 15) used the dedicated PDF package, fictional entries and the production editor. The test subclass gives each document a new random name. It checks that the bytes retrieved from the selected provider exactly match the encrypted bytes originally sent to the picker.

| Check | A069 | T450H |
| --- | --- | --- |
| System picker, Downloads and My Drive | Passed | Passed |
| Cancel in both destinations and discard the pending PDF | Passed | Passed |
| Release persisted PDF test grants | Passed | Passed |
| Local and Drive exports rendered identically on the same phone | Passed | Passed |
| Android PDF renderer rejected a wrong password and rendered each page | Passed | Passed |
| Drive viewer opened Downloads and Drive documents | Passed | Passed |
| Files by Google opened Downloads and Drive documents | Passed | Passed |
| 25,000 characters including a 400-character unbroken word | 9 pages | 7 pages |
| 25,001 characters | Rejected | Rejected |

Drive was version 2.26.502.0.all.alldpi and Files by Google was 1.13615.1043354034.0-release. Both readers kept the document protected after a wrong password. The correct password revealed the report. Poppler independently confirmed AES-256 and rendered the saved bytes. The multilingual test included accented Latin, Greek, Ukrainian, Japanese, Arabic and Hindi. It checked visual output, without assessing translation, screen readers or text extraction fidelity.

The first A069 render left the final sentence alone on page three. The corrected layout uses slightly tighter spacing, drops trailing blank lines and moves context with a short final section. Both phones rendered all 60 numbered entries and the closing sentence in two pages. Font metrics still vary between devices.

### Repeat with fictional data

Use the instrumentation command above with each phase in place of `pdf`.

1. For `pdf-cancel`, back out of the actual picker. The app should discard the pending export. For `pdf-local` and `pdf-drive`, choose Downloads and My Drive respectively. Keep the new suggested filename. Never overwrite an existing document.
2. Run `drive-local`, `drive-drive`, `files-local` and `files-drive`. The first word selects the reader, the second selects the document. A passing launch only verifies the file fingerprint and sends the intent. Verify the password prompt, rejection and visible pages in the reader itself.
3. Run `pdf-release` after testing to release the sandbox's persisted read permissions. The files remain where they were saved. Reading a file through Drive on the same phone does not establish remote sync.

The signed tester build and 18 Android host suites passed. Review dependency updates and required third-party notices before distributing a release.
