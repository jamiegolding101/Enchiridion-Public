# Android 0.60 · Report access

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
