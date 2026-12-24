# Android 0.93 (61) and the practitioner appointment

This private build adds an on-screen alternative to handing over a PDF. Use fictional reports and accounts for rehearsal.

## Try it together

1. Start the [local practitioner hub](PRACTITIONER-HUB-092.md) and sign in as an approved practitioner. Confirm the name and practice on the personal dashboard. The checklist has no submit button. Clear it between visits and sign out when finished.
2. On Android choose **Menu → Prepare for appointment → Review report**, or open an existing report draft. Edit the wording privately. A saved summary can also be edited through **Share summary**.
3. For a conversation without a file, choose **Show on this phone**. The patient keeps hold of the phone. **End review** returns to the editor. This view does not lock the phone to one screen. Cancel to leave without sending.
4. If a copy is wanted, agree on its use and retention first. Use **Share PDF**, give explicit consent, set a fresh password and select **Choose recipient**. Check the person and device together. Give the password separately in person. Open the file locally and close the reader after use. Copies already received cannot be recalled.

The dashboard cannot verify the device in the Android chooser. The local account system, Squarespace memberships and Fern trial are separate. No login, file or patient information passes from the phone to this checklist. The updated Squarespace guide is a local template only.

## Verification

The unsigned bundle passed packaging validation. SHA-256 is 17105567DF03E6E732096E61196D29292155FD81C5BB3DA7E81DCA539C4F5E79.

Both connected Android phones passed appointment, sharing demo, review flow, PDF, recent summaries and discoveries using the separate offline Play QA package. Appointment checks cover the edited text in a read-only window and saving the draft after closing it. The six phases do not establish a live recipient transfer or independent practitioner use. The complete Node run passed 89 tests, including local dashboard isolation and checklist controls.

The [release holds](ROADMAP-099.md) remain in effect. Production access, real membership isolation, external review and signed distribution remain unverified.
