# Enchiridion · Readiness for 0.99

**Build 108 was a testing prerelease.** Check the current project status for production availability.

[Current project status](PROJECT-STATUS.md) · [Volunteer testing only](TESTING.md#install-on-a-phone) · [Automated checks](TESTING.md#run-the-offline-test-apk)

Build 108 adds date shortcuts and navigation at both ends of long search results. Remaining Android checks include screen reader feedback, screen lock during PDF preparation, external PDF handoff and independent beta testing.

Build 67 was the earlier commercial review candidate. The [release record](PLAY-RELEASE-099.md) distinguishes the commercial preview from the all-feature rehearsal. Earlier evidence below does not certify a new build.

| Version | Evidence available | Required before marking complete |
| --- | --- | --- |
| 0.32 | Appointment preparation complete on the supplied roadmap. Fictional Android preparation checks passed. | Retain regression coverage. |
| 0.33 | [Report editing and drafts](QA-2026-12-22-android-033.md) are implemented. | Verify the final export, exclusions, edits and restored drafts in the signed build. |
| 0.34 | [Backup and recovery](QA-ANDROID-034.md) include conflict and interrupted-write handling. | Restore a verified copy to a clean replacement phone with both recovery methods. Compare entries, reports and saved replies. |
| 0.35 | [PIN, biometrics and privacy](QA-ANDROID-035.md) and manual lock are implemented. | Check real biometric cancellation, fallback, idle lock, account switching, blocked previews and device credential changes. |
| 0.36 | [ChatGPT and onboarding](QA-ANDROID-036.md) have owner rehearsal evidence and synthetic recovery tests. | Confirm external access and live performance with fictional accounts and data on the approved client. |
| 0.37 | [Owner rehearsal](QA-ANDROID-037.md) did not include invited testers. | Approve a testing plan, then collect independent tester evidence through an authorised channel. |
| 0.38 | [History and comparisons](QA-ANDROID-038.md) support selected evidence. | Check long, sparse and contradictory journals for accurate source coverage. Keep claims descriptive. |
| 0.39 | [Reminder and consent controls](QA-ANDROID-039.md) exist. | Verify opt-in, expiry, withdrawal, permission denial, reboot and time-zone changes. |
| 0.40 | [iPhone parity](QA-IPHONE-040.md) remains open. | Separate iPhone build, physical device and beta evidence. Android results cannot establish iPhone behaviour. |
| 0.41 | [Scheduled encrypted copies](QA-ANDROID-041.md) use selected storage providers. | Verify two natural scheduled rotations, offline retry, loss of access and independent restoration. |
| 0.50 | [Password-protected PDFs](QA-ANDROID-050.md) are implemented. | Confirm readability, password handoff, provider failure and long reports with independent readers. |
| 0.60 | [Sharing controls](ANDROID-060.md) include a disconnected demo. | Test production link access, recipient verification, revocation and audit history on a reviewed service. |
| 0.70 | [Fern Practice](PRACTITIONER-070.md) is a paired demonstration. | Establish hosting, key custody, practice verification and incident response. Keep real records out of the demo. |
| 0.80 | [A$15/month practice plan](PRACTITIONER-080.md) is simulated. Collaborative goals use fictional examples. | Confirm the sales channel and payment obligations, implement real entitlements and test renewal, cancellation, refund and failure. Preserve independent consent for progress sharing. No charges authorised. |
| 0.85 | [Practitioner AI preparation](PRACTITIONER-085.md) uses separately approved fictional material. | Validate minimum necessary disclosure, provider eligibility, withdrawal during processing, audit and independent review. |
| 0.90 | [Combined rehearsal](PRACTITIONER-090.md) uses fictional patients. | Complete [independent patient and practitioner trials](PRACTITIONER-PILOT.md). Two Android versions represent platform coverage, not participant evidence. |
| 0.96 | Backup comparison counts and migration instructions. | Repeat on a clean destination with both unlock methods and two independently verified copies. |
| 0.97 | The local owner desk can restore a suspended user with a new password while leaving the previous one disabled. | Verify identity, revocation and second-factor controls with the production account provider. |
| 0.98 | Optional iPhone device authentication and a lock screen are implemented in source. | Test authentication, cancellation, backgrounding and recovery on Apple hardware. |
| 0.99 | Two unsigned builds and local validation are available. | Resolve the release blockers below and retain evidence for the final signed artifact. |
| 1.0 | Commercial launch is on hold. | Owner approval after all applicable checks and Play review. No automatic promotion. |

## Android backup review in development after 0.99

The original 0.99 owner build predates this change. The offline QA app uses the same version label, so check the revision and APK hash in the [QA log](QA-BACKUP-V1.md). **Check this journal** identifies the app by launcher name and package and shows counts by review period. Different installations keep separate journals. The app reads only its own records.

After confirming the recovery key, choose **Review backup**. The counts come from the same snapshot that was encrypted. Check the app and counts before choosing a new file. If you expected writing but see **Save without entries or reviews**, cancel and check your other installations. A draft-only backup can still be useful. Keep older copies until you verify the new file with both credentials and compare the restored records.

After saving, select **Check file just saved** and confirm the device lock. Enter the password you recorded and choose **Verify with recovery key** to check your other credential. The app reads the file again each time. If its contents change, the shortcut stops and discards the earlier check. The shortcut lasts only on the save result screen. Later, use **Check or restore a backup** to select the file again.

If Android denies access or the file cannot be read completely, the app drops the earlier check and returns to **Backup & recovery**. Check that the file is available. Select it again using **Check or restore a backup** and confirm the device lock. A storage failure is not evidence that your password is wrong. Either credential can still unlock an intact backup. Checking both is recommended before changing phones, not a requirement to recover your journal.

### Next recovery checks before release

1. **With the phone owner:** follow the [field checklist](QA-BACKUP-V1.md#owner-operated-checks) on the spare with fictional data. Test cancellation, the real lock prompt, two independent storage destinations, loss of access and retry. Keep older known-good copies. Check how each provider handles duplicate names and replacement before trusting it with an existing backup. The manual save path requests a new document but opens the returned location for truncating writes. Readback alone cannot protect against a provider returning the wrong file.
2. **With a schedule running:** observe two natural rotations, including an offline retry. Record which copy is still readable after each attempt. An early job started by a developer does not count.
3. **With a second authorised test phone:** restore each way into clean test storage, restart, compare all portable data and check that a later edit survives a conflicting restore. Repeat through the real provider and on the final signed candidate. A second store on one phone cannot establish recovery after losing that phone.

The all-feature V1 scope above is unchanged. These development checks do not update the owner installation or either unsigned 0.99 bundle. Allocate a fresh version code before distribution.

## Release blockers to close in order

1. **Services and product scope.** Confirm the public ChatGPT client, practitioner identity system, secure deployment, support arrangements and commercial billing. If a feature cannot ship, obtain a scope decision before changing the all-feature plan.
2. **Privacy and safety.** Complete the [privacy review](PLAY-PRIVACY-094.md), independent security review and Australian legal and compliance review. Resolve critical and high-risk findings. Verify consent and deletion across device, backups, provider and recipient copies.
3. **Final artefact.** Establish upload-key custody, verify signing and conduct release testing using only fictional records. Confirm upgrade paths and data recovery before any migration. Record the tested hash, versions, results and unresolved limitations.
4. **Store and distribution.** Complete the [Play listing](PLAY-LISTING-094.md), support and policy pages, declarations, visual assets and testing requirements. Obtain explicit authorisation for each external step. Public release remains a separate decision.
