# Android 0.60 · Report access

For a connected demonstration with a computer, see the [0.70 Fern Practice USB trial](PRACTITIONER-070.md). The 0.60 rehearsal described here stays on the phone.

## What works now

**Menu → Sharing demo** opens a local rehearsal with one fictional appointment report and a fictional practitioner. It accepts no report input, reads no drafts and sends no messages. The app builds sample addresses in memory and displays only the proposed host. It never opens, copies or sends the addresses. The access history lives in memory until the demo ends. Alerts are on-screen messages only.

The reviewed PDF and plain-text export paths remain separate. Ending access to a future online report cannot recall a downloaded PDF, forwarded text, screenshot or other copy.

## Try the demo

1. Read the sample report and recipient. Choose one hour, 24 hours or seven days. Confirm the copy and person. Changing the duration clears that approval.
2. Create the demo link. Try the same link as another practitioner, a clinic inbox and the approved individual. Only the approved person can read it.
3. Replace the invitation and try the old link as the correct recipient. Access should be denied. The new address keeps the original copy, recipient, practice and deadline. Switch off alerts and open the new invitation. The history still records the event.
4. Cancel revocation once, then confirm it. Retry as the approved individual. Access should be denied.
5. Reset the demo and create a fresh link. Simulate expiry. The phone clock and scheduled backups are unaffected.

## Code guide

- [ReportAccess](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev/ReportAccess.java) models a single approval. A reference locates an approval. The visitor must separately match the verified individual and practice. Revoke and open use the same lock so a later open cannot read a revoked snapshot.
- [ReportInvitation](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev/ReportInvitation.java) builds the proposed HTTPS address from a random reference. The exact address must match before the access check. Replacing an invitation invalidates the previous address without creating new consent.
- [SharingDemoActivity](../android/app/src/main/java/au/equinoxsolstice/enchiridion/dev/SharingDemoActivity.java) supplies sample identities and times. The role buttons deliberately simulate identity checks. They provide no real authentication.
- [ReportAccessChecks](../tests/ReportAccessChecks.java) uses a controlled clock. Run `./scripts/Test-AndroidHost.ps1` to test the rules alongside earlier features.
- Build with `./scripts/Build-Android.ps1 -AccessQA`. Install the resulting access QA APK separately. Its package has no internet permission and no launcher. Run the following once for each selected device.

```powershell
adb -s SERIAL shell am instrument -w -e phase sharing au.equinoxsolstice.enchiridion.access.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks
```

## Device checks · 24 December 2026 AEDT

Both phones upgraded in place from Owner 0.41 (49) to Owner 0.50 (50) built from `ea5506d`. Both installed APKs matched SHA-256 `1B633F2EE53CBD6F9C909F8B3B6269B44ECC755B3D10853BFE1A4A525C646899`. Original installation times were unchanged. The Owner journals were not opened.

A069 and T450H each passed the 42 checks and actions for the separate 0.60 (51) sharing demo. Both 0.41 fictional Drive jobs still showed the original first success, unchanged settings and the original scheduled window after the upgrade and the demo. Neither job was forced. A natural second write was still pending.

All 19 host suites passed, including 33 report access checks. The checks exercise exact expiry, earlier clock values, consent, link replacement, cross-practice rejection, owner-only management and alert changes. They do not validate a live service or external identity verification.

## Squarespace and Android

On 24 December 2026 the Squarespace account listed `www.equinoxandsolstice.com.au` for Equinox and Solstice Health and Wellness. The public site and root domain resolved. The proposed `share.equinoxandsolstice.com.au` host did not resolve. No DNS changes were made.

Keep the public website for information and support. Never send invitation references or report data to Squarespace forms, analytics or public pages. The proposed format is `https://share.equinoxandsolstice.com.au/r/<random-reference>`. No person, clinic, report title or password belongs in this URL.

The rehearsal has no Android web intent filter. Before enabling a live route, deploy the reviewed service on the dedicated host and verify domain ownership, HTTPS and server-side identity checks. Publish [Android Digital Asset Links](https://developer.android.com/training/app-links/configure-assetlinks) for the approved release package and app signing certificate. Keep local development keys out of that file. Limit the Android route to that host and report path, test verified handling and provide an authenticated browser fallback. Never redirect an unrecognised report link to the public site.

The domain and replacement update passed 52 checks and actions on each phone in the isolated package. All 19 host suites passed, including 53 access checks. These include the public Squarespace host, alternate addresses, changed links, expiry after replacement and unauthorised replacement attempts. No live website was used for these tests.

## Practice membership trial

The demo now checks the approved individual and practice against a simulated directory, separately from the visitor's session. A stale session alone cannot reopen a report. No directory or internet service is connected.

1. Open the report as Sam, then simulate a directory outage. The same visitor is refused. The owner can revoke but cannot replace the invitation.
2. Restore the directory check while the link is still valid. A confirmed match can resume access until the original deadline. Recovery after revocation or expiry cannot reopen it.
3. Simulate leaving the practice or loss of verification. Both permanently end that approval. Returning to the practice requires fresh consent.

On 24 December, A069 and T450H each passed the expanded 81 checks and actions. All 19 host suites passed, including 69 report access checks. The model detects changes it observes. A real directory must also track membership changes between requests, for example by assigning a new membership identifier after someone rejoins. The online service must use a bounded timeout and confirm current time after remote checks before releasing any report.

## Local HTTPS backend trial

This is a separate Android test app. The owner app and Sharing demo do not connect to it. The server accepts exactly one fictional sentence. It has no connection to Squarespace, Google Drive or a real practice.

1. In PowerShell 7 at the repository root, set `$env:TRIAL_PWSH = Join-Path $PSHOME 'pwsh.exe'`. Use Node 24 to run `node --test backend/maintenance.test.mjs backend/windows-key.test.mjs backend/accounts.test.mjs backend/sharing.test.mjs`. The Windows suite checks key protection, rotation, disaster recovery, account recovery, sharing rules and restart behaviour.
2. Build with `./scripts/Build-Android.ps1 -BackendQA`. This creates a separate app with internet permission, no launcher and package name `au.equinoxsolstice.enchiridion.backend.journalqa`. The offline AccessQA build stays separate.
3. Connect one authorised A069 and one T450H by USB. Run `node backend/phones.mjs`. The script uses the Android SDK and Android Studio's bundled JDK. Set ANDROID_HOME or TRIAL_JDK for custom tool locations.
4. Check for two passing directions and two USB route removals. If interrupted, inspect `adb reverse --list` on each phone and remove only the trial mapping. The test app stays installed for reuse.

[The runner](../backend/phones.mjs) creates a temporary certificate, listens on the computer's loopback address and forwards one unused port over USB per phone. [The Android client](../qa/java/au/equinoxsolstice/enchiridion/dev/BackendChecks.java) reads fictional credentials from private test storage, deletes the input and signs in over HTTPS. After each authenticated operation it signs out and checks that the same token is refused. The runner passes the fictional invitation to the other phone. It never opens the proposed web address.

[The service](../backend/sharing.mjs) checks each request against host-issued identities. Replacement changes the address and preserves the deadline. A missing directory record pauses access. An observed change of practice, verification loss or shared mailbox ends access. [Account authentication](../backend/accounts.mjs) checks passwords against individually salted scrypt hashes. Five failed attempts suspend sign-in for that account until the oldest failure leaves the one-minute window. Sessions expire after 15 minutes and end on logout or server restart. A successful sign-in identifies an account. The practice directory is still fictional.

### Practitioner verification and consent

[The fictional practice](../backend/phones.mjs) issues a random code to Sam Reed and gives the server its digest. This simulates an independent practice check. The code expires after ten minutes. [The verification service](../backend/practitioners.mjs) accepts it once from the matching signed-in individual only. It checks the fictional registration, practice, membership identifier and validity period. A colleague or shared inbox cannot complete the check. No professional register, external identity provider or real practitioner has been contacted.

Verification persists across ordinary restarts. The service checks the current directory on every report open and invitation replacement. Changing the membership identifier prevents an old approval from carrying over when someone leaves and rejoins. Practitioner recovery and disaster restoration require fresh verification. The trial operator is responsible for issuing a new code through the simulated separate channel.

[The Android review screen](../qa/java/au/equinoxsolstice/enchiridion/dev/SharingReviewActivity.java) shows the single fictional report, recipient, practice, appointment purpose and one-hour duration. Approval and alerts start unchecked. The signed-in owner can inspect the consent receipt, change alerts and revoke future access. The receipt records version, approval time, expiry, recipient, practice, purpose and status. Replacing the invitation preserves the original expiry. Revoking access does not recall saved copies.

### Access notifications

The signed-in owner's inbox receives generic notices for an opening, expiry, withdrawal or observed membership loss. An unread notice contains a random ID, event type and time. The newest event replaces the older notice for that approval. Marking a stale notice as read cannot hide a newer event. Muting clears the pending notice and leaves access history intact. The inbox returns the latest 20 pending notices per request. Expiry is evaluated on access or inbox refresh.

These are in-app notices retrieved on demand. There is no background push, email or lock-screen delivery. The phone runner drives the review and inbox screens using Android instrumentation. They are separate from the everyday journal and from manual account recovery.

### Squarespace practitioner preview

The contributor-only page at `/practitioner-preview` sits under Not Linked. It is disabled for visitors with no page password. Its static fictional timeline explains the approved summary, opening and early withdrawal. Squarespace receives no report content, invitation addresses, practice verification codes or app sessions. The demonstration has no sign-in or live dashboard connection.

### Two-phone verification and consent trial · 24 December 2026 AEDT

A069 and T450H passed 40 scenarios in each direction. The runner checked wrong and reused practice codes, another practitioner, owner-only receipts, explicit approval, marking notices read, muting, revoking, expiry and fresh verification after disaster restore. It removed the temporary USB routes and disposable database and key. Both backup scheduling hashes were identical before and after. Both jobs remained queued in their original windows. The second natural write was still pending.

### Encrypted storage and restart checks

[The vault](../backend/vault.mjs) encrypts a snapshot containing the account records, recent failures, approvals, fictional report copies, invitation addresses, access events and latest observed time. SQLite stores the AES-256-GCM ciphertext, fresh nonce and authentication tag. A nonce is a value used for one encryption. The tag lets the service reject a changed record or incorrect key. A transaction commits the decision and history together before returning success. One snapshot is suitable for this small trial. It does not provide rollback protection against replacing the whole database with an older valid version.

### Local server key management

[The Windows key helper](../backend/windows-key.mjs) creates a fresh 32-byte database key. [PowerShell](../backend/Protect-TrialKey.ps1) uses the Windows Data Protection API (DPAPI) under the current Windows user to protect it. The protected file lives under `%LOCALAPPDATA%\Enchiridion\TrialKeys`, separate from the database. The server receives a key identifier. Every server process opens the protected file itself. The test harness never passes the plaintext key to Android.

For a new fictional vault, create the protected key once with createProtectedKey and keep its identifier with the server configuration. Supply the database path, key identifier and initial accounts on first startup. Reopen with the same path and identifier under the same Windows profile, omitting initial accounts. A duplicate key, missing file, failed unlock or failed database verification stops startup. Do not generate a replacement for a missing key. The phone runner deliberately removes its own disposable key and database after the test.

A recovery code cannot reconstruct the database key. Losing that key or its Windows profile could make the data inaccessible. Other processes running as the same Windows user may also be able to unlock the key. A separate disaster backup can recover the snapshot taken at backup time. Production key custody and hosting remain open.

### Rotate the database key

[Offline maintenance](../backend/maintenance.mjs) works on a stopped service. The source and destination each specify a database path and a Windows key identifier.

1. Stop all writers. Keep the original database and key together as a rollback option.
2. Give rotateKey a fresh destination. It creates a new protected key and encrypts a copy with that key. It reopens the file and checks that the decrypted contents match the original.
3. Start the service against the verified destination. Only retire the original pair after checking startup. If the copy fails, keep the original pair and investigate the incomplete destination. Never reuse its name or key.
4. In the phone trial, the authorised practitioner must still be able to open the current invitation after rotation. The replaced address must still fail.

### Restore after losing the server database and key

The operator calls createDisasterBackup with a fresh backup path while the service is offline. It verifies the encrypted copy and returns an independent 32-byte recovery key. A real operator would need to store that key in separate protected custody, keep a record of the latest verified backup and test a second host. Losing the recovery key makes that copy unusable. The trial simulates separate custody in the runner's memory. It does not write an off-site backup or provision an external key store.

After verifying the copy, the phone test removes only its disposable server database and Windows key. It runs restoreDisasterBackup with the backup, its separate recovery key and a new destination. The restore closes every active invitation and removes those report copies. It preserves history through the snapshot, leaves prior revocations in place and issues fresh fictional credentials and codes for each account. This prevents older snapshots from silently restoring access. Owners must approve new shares. Changes after the backup are unavailable.

The runner holds replacement credentials only for testing. Secure real-world distribution, verification of account holders and reconciliation of changes since the snapshot remain open. No public API exposes server maintenance.

### Recovering a fictional account

The runner simulates giving each account holder two independent random recovery codes at enrolment. It keeps them in memory for the trial. The server stores only their digests. Android submits an account ID, one unused code and a new password over HTTPS. The old password used by the test to simulate an existing session is never part of the recovery request.

A successful transaction consumes that code, changes the password and advances the account's session generation. Every protected operation checks this number so even a session on another running service instance loses access. Recovery preserves the owner, sharing history and current permissions. Five invalid codes in a minute temporarily block further recovery attempts while leaving ordinary login available. The other unused code remains valid. The separate [Android recovery screen](../qa/java/au/equinoxsolstice/enchiridion/dev/AccountRecoveryActivity.java) masks codes and passwords, checks password confirmation and clears sensitive fields after a response. A network failure gives different guidance from a rejected code. Recovery kit distribution, replenishment and assisted identity verification remain open.

To try the form manually after the setup above, run `node backend/phones.mjs --manual`. Each phone gets a two-minute turn. The runner fills the fictional ID and code. Enter a new fictional password twice, tap **Reset password**, read the result and tap **Close**. The runner removes the trial data after the session. The everyday app and offline sharing demo do not connect to this service.

### Rotation, disaster restore and Android form results · 24 December 2026 AEDT

BackendQA 0.60 (51) passed 24 automated scenarios in each direction between A069 and T450H. On both phones, Android instrumentation filled the actual recovery fields, pressed the reset button, checked mismatch and rejection messages, verified success and confirmed that the code and password fields were cleared. The manual mode was not part of this automated run.

Two offline rotations preserved authorised access. Two restores succeeded after removal of the original disposable database and key. The old passwords, unused old recovery codes, open invitations and revoked links all failed after restore. The new credentials allowed access to the retained history. Both temporary USB routes and the fictional database and key were removed.

All 17 backend tests and 19 Android host suites passed. The backup job configuration hashes matched before and after the tests. Both daily jobs remained queued for their original windows. The natural second write was still pending.

### Earlier recovery results · 24 December 2026 AEDT

The legacy Windows PowerShell runtime refused the helper before testing began. Using the workspace's PowerShell 7 runtime resolved that without changing system policy. BackendQA 0.60 (51) then passed 19 scenarios in each direction between A069 and T450H. Each phone recovered the other phone's fictional account. Invalid codes, the previous password, an earlier session and code reuse failed. The recovered account retained its history and could replace and revoke the invitation. Ten complete server restarts reopened the protected key and encrypted database.

All 14 backend tests and 19 Android host suites passed. Both USB mappings, the disposable database and its protected key were removed. The two daily backup jobs remained queued in their original windows with unchanged configuration hashes. The second natural write was still pending.

### Earlier encrypted storage trial

On 24 December 2026 AEDT the first anonymous test stopped because the runner sent a null account. Omitting that field fixed the client input. The complete rerun passed 15 scenarios in each direction on A069 and T450H, including wrong passwords, anonymous access, authenticated sharing and logout. Each direction restarted the server after creation, replacement, revocation and a simulated hour of elapsed time. Both temporary USB routes were removed. Both daily backup jobs retained their scheduled windows and identical configuration hashes. The natural second write was still pending. All ten backend tests and 19 Android host suites passed.

### Earlier in-memory trial · 24 December 2026 AEDT

Both directions passed 14 requests each on BackendQA 0.60 (51). Each phone created an invitation, replaced it, revoked it and checked history as owner. Each also read the correct copy as the approved practitioner. The service denied anonymous and unrelated readers, another owner's revocation, stale invitations, revoked access and access at the expiry boundary. Only the test server clock advanced. Both USB mappings were removed.

The backup schedule file hashes matched before and after on both phones. Both daily jobs remained waiting for their original windows. A natural second backup was still pending. All five backend tests and all 19 Android host suites passed.

## Proposed online service for independent review

Keep real reports out of this workflow until the service design and implementation have been independently reviewed. This section describes work still to do.

| Operation | Required behaviour |
| --- | --- |
| Approve | Authenticate the patient. Show the final edited snapshot, named verified person, practice, purpose and exact expiry. Bind consent to that report version. Reject a changed version or changed recipient without fresh consent. |
| Invite | Issue an opaque reference. Keep report text, identities and credentials out of addresses and notifications. A shared clinic inbox may receive an agreed administrative notice only. It cannot be a report recipient or an identity verification channel. |
| Open | Resolve the signed-in individual and current practice membership from the service. Never trust an identity or verification flag supplied by a client. Check server time, scope, verification, revocation and account state on every request. Deny by default if a dependency is unavailable. |
| Revoke | Require the owner. Serialize revocation with opening, invalidate pending invitations and prevent further reads. Confirm only after durable storage succeeds. Show a pending state when offline and reconcile on reconnect. |
| History | Store the consent version, approved scope, recipient, expiry, decisions and revocation times. Restrict history to its owner. Separate operational logs from consent records and exclude document contents and link secrets. |
| Alerts | Record the access decision independently of notification preferences. Use generic notices. Opening a notice must require a fresh access check. Apply rate limits to prevent repeated denials from flooding the owner. |

Before connecting Android, agree on identity verification, service hosting, key management, deletion, retention, support and incident handling. Test with fictional accounts across two independent practices. Include an intercepted link, a deactivated account, a practitioner moving practice, concurrent opening and revocation, expired sessions, retries, service outages and a replacement phone. Require a review of service-side enforcement before enabling real data.
