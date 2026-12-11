# Enchiridion MVP — 1 January 2027

Updated 12 December 2026. Dates use Australia/Sydney time.

## Agreed outcome

Invited testers can install and use Enchiridion on Android and iPhone. Direct ChatGPT account connection is required; copying prompts into ChatGPT does not satisfy the AI requirement. Spend nothing on additional services before 25 December. Later spending also requires the owner's approval.

Completion means working tester installations on both platforms, including one successful direct AI request on each. Source code, a simulator build, a protocol test, and a manual ChatGPT handoff are intermediate milestones.

## Current evidence

| Area | Evidence | Remaining work |
| --- | --- | --- |
| Android journal | Native 0.12 rebuilt, signature-verified, installed in place and cold-launched on 12 December | Tester distribution and a synthetic data-preservation check across versions |
| Android device tests | 216 journal checks passed on the A069/API 37; the latest protocol-only run passed 40 native ChatGPT checks | Extended reminder delivery and update-preservation checks |
| iPhone | 0.13 Xcode simulator build and prompt checks pass at `366242e`; all 51 review, goal, migration and storage checks pass | Finish simulator UI/device QA and signing/distribution; custom habits, targets and reminders remain Android-only |
| Direct ChatGPT | 13 Node and 40 native Android protocol cases pass; Android fixed live sample succeeded with `gpt-6.3-astra`, completion and remote revocation confirmed | Prove iPhone route, production credential lifecycle and journal integration |
| Android account storage | 20 synthetic Keystore vault checks and a separate-process restart check pass; account binding, tamper rejection and stale-save rejection covered | Connect the tested foundation to refresh, account UI and consent-aware journal inference |
| Web companion | Eight model/API tests and browser persistence checks pass on 11 December | Remains a companion; not accepted as a substitute for the mobile MVP |
| Source hosting | 47 source files imported into private `jamiegolding101/Enchiridion` and verified against local Git blob hashes; existing license preserved | Keep tested source and QA results current |

## Budget and build route

No paid Mac, hosted service, subscription, API fallback or developer enrollment has been provisioned. Do not assume future spending is approved.

The current zero-spend compile route is standard hosted macOS Actions in the private GitHub repository. On 11 December the account UI showed GitHub Free, no current-month usage, and an existing account-wide Actions budget of $0 with usage blocked. GitHub documents that budgets control paid use, separately from included compute. No billing settings were changed. Recheck this limit and available allowance before each private build; leave it at $0.

`.github/workflows/ios-checks.yml` is manual-only. Private builds require explicitly setting `included_only` after that check. The job uses a standard Mac runner with a 30-minute timeout and uploads no artifacts or caches. It checks out the exact revision and runs `scripts/Check-iOS.sh`, which compiles synthetic Foundation checks and the unsigned simulator app. It does not sign, upload or distribute an app. GitHub Free currently includes $12 USD of monthly compute; standard Mac time deducts $0.062 USD per minute from that allowance. These are allowance deductions, not permission for paid overages.

The owner-created private repository already includes a root MIT license. Preserve it unchanged. Public publication remains undecided and is not authorized. Do not upload build directories, keys, runtime data, exports, personal journal files or credentials. This local workspace is not yet a Git checkout.

An unsigned simulator build does not install on testers' iPhones. Apple's supported TestFlight path requires Apple Developer Program membership, an App Store Connect app record, signing and a beta review for the first external build. Enrollment and review completion cannot be guaranteed by a particular date. Waiting until 25 December to begin that path puts 1 January at risk. A Windows macOS VM is not the established release route for this plan.

## Direct ChatGPT gate

OpenAI documents an OSS/local-app route with dynamic registration, a stable host identifier, PKCE, state/nonce validation, ID-token signature verification and an HTTP loopback callback. Its native-mobile guide describes a reviewed public client with HTTPS Universal/App Links. On 12 December the Android QA connection check completed browser authorization, verified identity, account models and a fixed live sample using `gpt-6.3-astra`. The response stream completed, and remote revocation was confirmed. The normal journal app is not yet integrated, and the iPhone callback route remains unproven.

Before building a production connection, prove the chosen mobile callback and account route using synthetic content on Android and iPhone. If a reviewed client is required, external access and review become release dependencies. Do not use another application's OAuth client ID or assume the owner's ChatGPT subscription is an app-wide API allowance.

`auth/chatgpt-plan.mjs` is an executable protocol spike for the documented OSS route. It is not wired into the apps or web companion. It keeps returned credentials in caller-owned memory; it does not implement production credential storage, refresh, account switching or sign-out. Synthetic tests verify callback binding, PKCE, ID-token checks, plan permission, account model listings, supported request parameters, terminal streaming events, errors and cancellation. They do not prove mobile eligibility or a successful live sign-in.

`ChatGptPlanProtocol.java` and `ChatGptPlanClient.java` provide native Android protocol/transport code. A separate QA-only activity uses them for one fixed sample message, without reading journal storage or storing tokens. Its result file contains only sanitized status, phase, exception class, model ID and revocation outcome. It has no paid API fallback. The normal Android journal manifest retains its existing network permissions; internet access and the connection-check activity are added only to the QA build.

Native production work must include protected platform credential storage, refresh-token rotation, sign-out/revocation, an account indicator, consent before sharing, exact selection preview, cancellation and rejection of late results after withdrawal. Use the account's available models and `store: false`, `stream: true`. Usage-limit failures stop the request; never switch silently to billable API use. Journal features stay available offline.

## Proposed delivery sequence

| Dates | Outcome and gate |
| --- | --- |
| 11–13 December | Owner chooses publication/license route; run first actual Xcode build; settle supported direct mobile account route |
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
