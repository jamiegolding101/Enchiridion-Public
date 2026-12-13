# Enchiridion 0.15 | iPhone beta preparation

This is an internal draft. No external invitations, uploads or account changes have been made.

## Beta app description

Enchiridion is a private journal for recording daily reflections, tracking habits and reviewing goals. Use it offline, revisit past entries and see your weekly and monthly patterns. Optional ChatGPT summaries let you review exactly what to share with OpenAI before sending. You can edit a copy of a saved summary and choose how to share it with a healthcare professional.

## What to test

Try a made-up entry and a goal. Check that both survive closing and reopening the app. Log water, open a weekly review, and mark a goal complete. Check that a completed daily goal stops carrying forward.

In AI summaries, save a made-up reply and open the share icon. Edit a copy, cancel, and check that the original is unchanged. Open the system share sheet, then dismiss it without sending anything. For direct ChatGPT testing, check the preview for private text and check your plan usage before sending a synthetic request. Report only the step, device model, OS version and non-sensitive error message.

## App Review notes

The journal opens without an account. Enable summaries in **Menu → AI summaries**. Use **Add ChatGPT reply** for offline testing. Custom generation initially excludes writing. With a supported ChatGPT account connected, **Insights** opens a whole-journal preview including writing, goals and reviews. The user can inspect each part and the request count before choosing **Send entire journal**. **Withdraw AI consent** removes saved summaries and disconnects accounts. To share a reply the user must open the share sheet and select the destination.

## Steps before external testing

1. Confirm the distribution route for plan access. Check [OpenAI’s local-app registration](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) and the [native mobile route](https://developers.openai.com/siwc/native-mobile) against the intended audience. Verify sign-in, reply, refresh and sign-out on an actual iPhone.
2. Obtain access to an authorised Apple Developer team. Confirm the release identifier `au.equinoxsolstice.enchiridion` is available to that team. Register it and create the matching App Store Connect record only with the owner’s approval.
3. Run `bash scripts/Check-iOS.sh --ui` on the exact release revision. On a trusted Mac with signing access, open `ios/Enchiridion.xcodeproj`, choose the team for the Enchiridion target, archive the Release scheme for a generic iOS device and validate it. Keep signing material off the repository. The simulator and unsigned CI artifacts cannot be installed by testers.
4. Supply an owner-approved feedback email and review contact in [TestFlight test information](https://developer.apple.com/help/app-store-connect/test-a-beta-version/provide-test-information/). Check the actual data flows, privacy disclosures and [encryption questions](https://developer.apple.com/help/app-store-connect/manage-app-information/overview-of-export-compliance/) before submission. The app uses system HTTPS, Keychain, PKCE hashing and signature verification. No export classification is assumed here.
5. After upload approval, use App Store Connect to process the signed archive. Verify the exact version and build number. Complete internal testing before [external group review and invitations](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers/). Use only approved private invitees and keep public links off.
6. Record the device, OS, app version and results for each [acceptance gate](MVP-PLAN.md). Keep personal writing, clinical details, credentials and private share destinations out of the report.
