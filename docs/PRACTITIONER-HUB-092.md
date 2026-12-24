# Running the private practitioner hub

Use fictional practitioners and reports only. No payment, email, remote server or Squarespace connection is needed. This rehearsal runs on your Windows computer with Node 24. Anyone controlling the console can manage accounts. Keep the console private and use a separate browser profile for the practitioner.

## Try the whole workflow

1. Double-click [Start-Practitioner-Hub.cmd](../Start-Practitioner-Hub.cmd). Leave the console open. Open the [owner desk](http://127.0.0.1:49772/owner). Type **owner** in the console, press Enter and paste the single-use key into the owner desk within five minutes. Requesting another key ends the previous owner session.
2. In a separate private browser window open the [local hub](http://127.0.0.1:49772/). Select **Request access**. Try Casey Trial, Wattle Sample and casey@example.org. Only @example.org is accepted. Never use personal details, identity documents, journal entries or real passwords.
3. Return to the owner desk. Click **Refresh requests**. Check the person, practice and work address. Tick the rehearsal verification box and choose **Approve and create page**. In a real service, you would independently check identity, professional registration where relevant and current employment. The checkbox cannot do those checks.
4. Copy the activation code into **I have an approval code** in the practitioner window. It lasts 15 minutes. Use a new fictional sign-in password of 16–128 characters. Sign in to see the personal dashboard. A second login ends the previous session. Both owner and practitioner sessions last 15 minutes.
5. If an unused code expires, select **Replace approval code** on the owner desk. This preserves the dashboard and cancels the old code. For a forgotten password on an active account, choose **Reset password**. Recheck the person, practice and work address. Confirm to end local sessions and disable the old password. Give the new code privately. Use **Activate a page** within 15 minutes to choose a new password for the same dashboard.
   - Use **Suspend access** to stop access temporarily. **Restore access** requires verification and a fresh login. Old sessions stay closed. The local hub cannot suspend a separate Squarespace membership.
   - If the previous password must stay disabled, choose **Restore with a new password** after rechecking identity and employment. The old password cannot be used during this process. The practitioner uses a fresh code to activate the same dashboard. The browser is asked to return to sign-in at expiry. Always sign out and close downloaded reports before leaving the computer.
6. Try a second practitioner at Wattle Sample in another browser profile. Pasting Casey’s private address there should show **Page unavailable**. Sign out when finished. Close the console with **exit**. Restarting keeps the accounts and ends all sessions.

## Prepare a Squarespace page manually

Approval creates a protected local dashboard automatically. The separate Squarespace guide contains appointment instructions and a reference that you can match to the local owner desk. Treat that reference as private. It grants no access. The guide has no login, file picker, private dashboard address, email, name or password.

1. In the owner desk select **Squarespace guide** for the approved person. Inspect the preview. Open **Copy HTML** and select all the text inside the field, or save the text file. The local preview uses the hub theme. Squarespace will use the site theme.
2. If preparing drafts in Squarespace, keep the site private. Start from a blank disabled page in **Not Linked** and duplicate it for each practitioner. Leave the original hub, the reusable template and dashboard demos intact. Verify the copy stays disabled. Not Linked alone only hides navigation.
3. Use the suggested title and slug. Add the HTML in an HTML code block, or copy the visible text into native text blocks. Never include an activation code, local URL, credentials or patient details. Keep the page disabled. Do not publish.
4. Check the desktop and mobile contributor previews and confirm a signed-out visitor cannot open it. Mark **I checked the disabled draft** in the owner desk. This is a manual record. The app cannot read or change Squarespace.
5. On departure, disable any separate site access, then use **Revoke access** and **Confirm removal** locally. Remove the separate Squarespace draft manually. Revocation closes the local session and removes the account. Already displayed pages and downloaded files cannot be withdrawn.

## Storage and backup

The local SQLite database is at `%LOCALAPPDATA%\Enchiridion\PractitionerHub\rehearsal.sqlite`. Passwords are stored as salted hashes. The file itself is unencrypted. The owner desk shows the most recent 20 of up to 500 activity entries. Removal leaves historical references and existing backups intact.

After closing the hub, double-click [Check-Practitioner-Backup.cmd](../Check-Practitioner-Backup.cmd). It creates a timestamped local snapshot under the same folder in `backups` and verifies a temporary copy. It never replaces your database. The unencrypted snapshots are for fictional rehearsal only. A backup on this PC cannot protect against losing the PC. Never replace the running database with an old snapshot. That could reinstate removed accounts.

### Recover a missing fictional profile

1. Choose a trusted snapshot created by the backup checker. For a replacement test profile, copy its whole timestamped folder into `%LOCALAPPDATA%\Enchiridion\PractitionerHub\backups` without overwriting an existing folder. Leave the original intact.
2. Sign in to the owner desk. In the private console type `review` followed by a space and the timestamped folder name only. Refresh the owner desk within five minutes.
3. Review the missing profiles. Only accounts active at snapshot time are considered. The hub skips existing IDs, matching work addresses and removals it can see in local history. A replacement computer may have no history and the log retains only 500 events. Check later suspensions, removals and employment changes independently. If unsure, leave the profile out.
4. Confirm each eligible person individually using **Create pending request**. The hub records the old reference in activity history and creates a new reference. Review the request and approve it separately using the ordinary identity checks. The practitioner needs a fresh code, password and dashboard address. Check the new visit guide separately.
5. Choose **Close review** when finished. Signing out, requesting a new owner key or starting another review also invalidates previous forms.

This process copies only the fictional name, practice and work email. It does not restore approval, credentials, sessions, draft checks, reports or journal entries. The snapshot contains private account data even after the review closes.

## In the appointment room

The patient opens **Menu → Prepare for appointment**, chooses the material and reviews the editable copy. The practitioner confirms their identity and shows the patient the receiving device name. Explain retention before sharing. The patient can cancel or keep a draft.

The patient taps **Share PDF**, sets a new 12–100 character PDF password, explicitly agrees to give the practitioner a copy and taps **Choose recipient**. Use a practice-approved transfer method. If compatible, Quick Share is one option. Double-check the actual receiving device. Android's chooser can also offer other apps. The hub cannot verify or restrict that choice.

Only the encrypted PDF goes to the chosen app. The source attachment allows new reads for up to five minutes or until replaced or the app process ends. A copy already obtained has no expiry. The patient communicates the PDF password separately in person. The practitioner opens it in a local approved reader and closes the reader separately after review. Signing out cannot recall a file, prevent external copying or close a PDF reader. There is no practitioner-to-practitioner sharing feature.

## Squarespace boundary

The original disabled Practitioner portal (private link omitted) introduces the hub and keeps Fern inside a fictional demo. Registration and login remain unavailable online. The local service owns account checks and dashboards. Squarespace receives no report, sign-in form, PDF password or activation code through this flow. Do not put a local address, a private dashboard URL or a template link in a public sign-in button.

Before actual onboarding, provide a separately hosted HTTPS service, durable protected account storage, verified email delivery, owner authentication and MFA, account recovery, practice verification and revocation, rate limits and audit records. Connect only its general request and sign-in URLs to the website after approval. Keep patient files out of the service. Test with independent practices before inviting real practitioners.
