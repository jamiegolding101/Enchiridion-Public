# Enchiridion MVP — 1 January 2027

Updated 18 December 2026. Dates use Australia/Sydney time.

## Agreed outcome

Follow the [product vision](PRODUCT-VISION.md). Prioritise daily writing and tracking, then honest whole-journal analysis with graphs. Prepare the Android pilot first while iPhone access is arranged. Keep the existing summary sharing flow available and defer additional practitioner work.

Invited testers can install and use Enchiridion on Android and iPhone. Direct ChatGPT account connection is required; copying prompts into ChatGPT does not satisfy the AI requirement. Spend nothing on additional services before 25 December. Later spending also requires the owner's approval.

Completion means working tester installations on both platforms, including one successful direct AI request on each. Source code, a simulator build, a protocol test, and a manual ChatGPT handoff are intermediate milestones.

## Current evidence

| Area | Evidence | Remaining work |
| --- | --- | --- |
| Android journal | The owner approved the in-place A069 update from 0.19 to the [private 0.21 kit](QA-2026-12-18.md) with the agreed Daily layout. Installation time and APK checksum were verified. [Tester guide](TESTER-GUIDE.md) | Owner's visual acceptance, an invited tester installation and a direct request |
| Android device tests | [0.21 focused checks](QA-2026-12-18.md) passed on the offline A069 sandbox, including the Daily order, restart and existing data. [0.18 upgrade and journal checks](QA-2026-12-17.md) cover the January draft, damaged entries, monthly charts, previews and sharing | Verify extended reminder delivery |
| iPhone | [0.15 build and simulator checks](https://github.com/jamiegolding101/Enchiridion/actions/runs/49062324345) passed, including the two-tap shortcut and unsigned device build. [TestFlight preparation](IPHONE-BETA.md) is drafted | Verify signing, live browser sign-in, direct replies and invited installation |
| Direct ChatGPT | Owner confirmed a live reply saved and reopened inside the Android journal on 0.14. The 0.18 whole-journal path passed offline Android checks | Verify the iPhone live flow, long-journal replies and eligibility for tester distribution |
| Android account storage | Keystore vault and restart checks passed. The main journal uses the vault for sign-in, rotating refresh tokens and local sign-out | Check real reauthorization and revocation across restarts |
| Web companion | Eight model/API tests and browser persistence checks pass on 11 December | Remains a companion; not accepted as a substitute for the mobile MVP |
| Source hosting | Private repository with the owner's existing license preserved | Keep tested source and QA evidence current |

## Budget and build route

No paid Mac, hosted service, subscription, API fallback or developer enrollment has been provisioned. Do not assume future spending is approved.

The current zero-spend compile route is standard hosted macOS Actions in the private GitHub repository. On 11 December the account UI showed GitHub Free, no current-month usage, and an existing account-wide Actions budget of $0 with usage blocked. GitHub documents that budgets control paid use, separately from included compute. No billing settings were changed. Recheck this limit and available allowance before each private build; leave it at $0.

`.github/workflows/ios-checks.yml` runs manually after verifying included compute and the $0 budget. It uses a standard Mac runner with a 30-minute timeout, checks the exact revision and uploads no artifacts or caches. Simulator UI tests use a local signature to exercise Keychain. The workflow does not sign for device distribution or submit any build. The documented monthly compute allowance is $12 USD, with standard Mac time at $0.062 USD per minute. Keep paid overages blocked.

The owner-created private repository already includes a root MIT license. Preserve it unchanged. Public publication remains undecided and is not authorized. Do not upload build directories, keys, runtime data, exports, personal journal files or credentials. This local workspace is not yet a Git checkout.

An unsigned simulator build does not install on testers' iPhones. Apple's supported TestFlight path requires Apple Developer Program membership, an App Store Connect app record, signing and a beta review for the first external build. Enrollment and review completion cannot be guaranteed by a particular date. Waiting until 25 December to begin that path puts 1 January at risk. A Windows macOS VM is not the established release route for this plan.

## Direct ChatGPT gate

The [local-app route](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) uses dynamic registration, an installation identifier, PKCE, a nonce, state and a loopback callback. The [native mobile guide](https://developers.openai.com/siwc/native-mobile) describes a separate route using registered HTTPS links. The owner confirmed a live Android checker result and an integrated Android journal reply. Physical iPhone sign-in remains unverified. Distribution eligibility needs separate confirmation.

The [OpenAI quickstart](https://developers.openai.com/siwc/quickstart) describes limited private access. Confirm eligibility for external testers using the [draft question](CHATGPT-INTEGRATION.md#distribution-question-for-openai) before inviting them. If a reviewed client is required, external access and review become release dependencies. Use only the app's issued client ID and the signed-in user's ChatGPT plan.

`auth/chatgpt-plan.mjs` is an executable protocol spike for the documented OSS route. It is not wired into the apps or web companion. It keeps returned credentials in caller-owned memory; it does not implement production credential storage, refresh, account switching or sign-out. Synthetic tests verify callback binding, PKCE, ID-token checks, plan permission, account model listings, supported request parameters, terminal streaming events, errors and cancellation. They do not prove mobile eligibility or a successful live sign-in.

`ChatGptPlanProtocol.java`, `ChatGptPlanClient.java` and `JournalChatGpt.java` support Android direct access. The separate QA-only activity uses the same protocol and transport for one fixed message. Version 0.13 adds internet permission in the journal. The offline journal sandbox explicitly removes it. The iOS counterparts use Security, Keychain, Network and the system authentication browser.

Native production work must include protected platform credential storage, refresh-token rotation, sign-out/revocation, an account indicator, consent before sharing, exact selection preview, cancellation and rejection of late results after withdrawal. Use the account's available models and `store: false`, `stream: true`. Usage-limit failures stop the request; never switch silently to billable API use. Journal features stay available offline.

## Proposed delivery sequence

| Dates | Outcome and gate |
| --- | --- |
| 11–13 December | Keep the repository private, verify Xcode compilation and test the Android account route |
| 14–18 December | Complete iPhone journal/review core and native direct connection on both platforms; synthetic regressions |
| 19–24 December | Test offline persistence, app restart, year boundary, failed saves, consent withdrawal, token expiry and usage limits; freeze tester scope |
| From 25 December | If approved and funded, finish Apple membership/signing and submit the first external TestFlight build immediately |
| 26–30 December | Tester installations, feedback, fixes and update-preservation checks on each platform |
| 31 December | Release candidate; working installation and direct AI proof on each platform |
| 1 January | MVP accepted only after the tester gates below pass |

These are target windows, not automatic future work or scheduled reminders. Replan immediately if direct mobile access or Apple distribution is unavailable; changes to the agreed platform/AI requirement need the owner's decision.

## Tester acceptance gates

- A new tester installs the Android beta and iPhone beta using documented steps.
- Daily writing and tracker entries survive offline close/reopen; browsing an empty day does not create data.
- Daily goals can be completed and unfinished goals carry forward; weekly and monthly reviews show useful local summaries and preserve missing data.
- Calendar, review navigation and 31 December / 1 January boundaries behave correctly.
- Direct ChatGPT sign-in completes; the selected account/model is visible. The tester can preview selected data, generate and revisit a reply inside the app.
- Declined consent, no network, expired credentials, cancellation and usage limits leave journal entries intact and show a recoverable outcome.
- AI withdrawal deletes locally saved insights, cancels requests and rejects late results; it preserves the journal and explains how to manage provider-side copies.
- Review one saved summary, edit a copy, cancel and verify that the original is unchanged. The care team share sheet must include only the edited text. Do not share test data with an actual clinician.
- Upgrade the beta without uninstalling and confirm the synthetic journal survives.
- Explain local-only storage and the absence of recovery/export before inviting testers to rely on the beta for irreplaceable writing.
- Record build version, platform/device, check results and unresolved issues. No critical data-loss or privacy defect remains open.

## Sources checked 11 December

- [OpenAI OSS/local-app overview](https://developers.openai.com/siwc/token-sharing-open-source)
- [Registration and loopback callback requirements](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
- [Native mobile client and HTTPS callbacks](https://developers.openai.com/siwc/native-mobile)
- [Commercial client access and review](https://developers.openai.com/siwc/request-client-id)
- [Account models and streamed inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)
- [Credential lifecycle](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions)
- [Preview limitations](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
- [Apple distribution requirements](https://developer.apple.com/documentation/xcode/distributing-your-app-for-beta-testing-and-releases)
- [External TestFlight review](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers/)
- [GitHub hosted Mac runners and public/private billing distinction](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- [GitHub included compute and current rates](https://docs.github.com/en/billing/concepts/product-billing/github-actions)
- [Paid budgets and included usage are separate](https://docs.github.com/en/billing/concepts/budgets-and-alerts)
