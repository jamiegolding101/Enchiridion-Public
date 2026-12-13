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
3. Run the private **iPhone source checks** workflow at the release revision. Check the unsigned archive and both simulator journeys, including the separate in-place upgrade. The next section describes signing on a hosted Mac. The unsigned archive cannot be installed by testers.
4. Supply an owner-approved feedback email and review contact in [TestFlight test information](https://developer.apple.com/help/app-store-connect/test-a-beta-version/provide-test-information/). Check the actual data flows, privacy disclosures and [encryption questions](https://developer.apple.com/help/app-store-connect/manage-app-information/overview-of-export-compliance/) before submission. The app uses system HTTPS, Keychain, PKCE hashing and signature verification. No export classification is assumed here.
5. After upload approval, [validate and upload the signed build](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/). Verify the version and build number in App Store Connect. Create an internal group before [external group review and invitations](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers/). Use only approved private invitees and keep public links off. Apple reviews the first external build.
6. Record the device, OS, app version and results for each [acceptance gate](MVP-PLAN.md). Keep personal writing, clinical details, credentials and private share destinations out of the report.

## Signing from Windows using a hosted Mac

The owner currently has Windows, with no Mac, iPhone or Apple Developer team available. The checks run on a disposable GitHub Mac. The ordinary workflow has read-only access, uses simulated accounts and discards its outputs. It cannot upload a build or send invitations.

Once the owner has approved an Apple team and a trusted signing environment, that team's authorised operator can use the same source on a Mac runner. This requires Xcode, XcodeGen, an installed Apple Distribution signing identity and a matching [App Store Connect profile](https://developer.apple.com/help/account/provisioning-profiles/create-an-app-store-provisioning-profile/). The signing environment needs separate approval before any signing material is provided. The project has no signing keys. Keep keys, passwords, profiles and tokens out of source, chat and logs. See [GitHub's hosted runner signing guidance](https://docs.github.com/en/actions/how-tos/deploy/deploy-to-third-party-platforms/sign-xcode-applications).

Run the offline checks first. The last command is for an authorised signing environment with the team ID and profile UUID already set.

```sh
python3 tests/ios-export.py
bash scripts/Archive-iOS.sh --distribution "$TEAM_ID" "$PROFILE_UUID"
```

This creates a local signed archive and attempts an IPA export for App Store Connect. The script checks the release identifier, build number, team, device platform, profile expiry and signing entitlements. It prints a SHA-256 checksum. An error means the output should be held for investigation. The export command makes no provisioning changes and does not upload the app. On an ephemeral runner, arrange an approved private handoff or separate upload step before the runner is discarded. Apple validation and delivery are separate from local checks.

The first physical test can take place on an invited tester’s iPhone running iOS 16 or later once Apple permits installation and the ChatGPT distribution route is confirmed. A tester should use a journal containing only made-up entries. Verify online sign-in, one direct request, reopening the reply after restart, and offline journal use. Keep only the build number and outcome. Do not request access to their phone or account.
