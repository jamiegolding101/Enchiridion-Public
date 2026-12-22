# Android 0.36 (45) verification

## Release decision

The Android 0.36 owner checks passed on both phones on 23 December 2026. The change is ready for the private main branch. No external tester has installed this candidate unaided. Direct ChatGPT testing remains owner-only pending [confirmation of eligibility](CHATGPT-INTEGRATION.md).

## Physical devices

The A069 (Android 17) and T450H (Android 15) ran separate test packages. The offline package has no internet permission. The owner package uses the real browser and provider. It requires the owner to approve consent, sign in and press Send. Neither package replaces the private beta.

Both phones passed the following offline checks with synthetic records.

- Fresh install, five tour pages, meal, mood, writing and help (23 actions and checks).
- Restart with all three entries, replay and skip the tour, verify AI remains off (13).
- Simulated usage failure, deliberate retry, one saved fictional reply and cancellation of a late response (27 before protocol cases).
- Network loss, expired connection, reauthorisation, access restrictions and preservation of the original records (70).

Both phones also passed discoveries (61), Ask My Journal (83), simulated keyboard layout (15), manual lock (22) and appointment preparation (83). Ask My Journal compared a populated synthetic journal request to its exact preview, then verified that the fictional request excluded those records. Four UI phases failed intermittently during back-to-back runs. A069 layout and appointment checks and T450H quota and question checks passed on rerun with a two-second pause between launches. The cause was not established.

## Live results

### Successful owner run on 23 December 2026

The installed owner APK on each phone matched the SHA-256 below. Both devices retained sign-in, verified the exact fictional preview, cancelled without saving, loaded the live model list and checked the plan permissions and request format. The owner pressed Send once per phone. The runner rejects any prompt other than the fixed fictional example.

| Device | Live request | Archive after a fresh process |
| --- | --- | --- |
| A069 | One new nonempty fictional reply saved | Passed, labelled reply reopened |
| T450H | One new nonempty fictional reply saved | Passed, labelled reply reopened |

Both runs verified that the archived record omitted the outgoing prompt. All 21 Node tests and 15 Java suites passed again. This establishes that generation worked at the time of the retry. The precise source and reset time of the earlier limit remain unknown.

### Earlier attempts

Both phones completed owner sign-in, cancelled a fixed preview without saving and loaded the model list. The owner reported a generic failure on both sends. On a deliberate retry the T450H delivered a structured stream error classified as usage unavailable. The diagnostic build grouped plan limits and request rate limits together. The specific cause remains unknown. The subsequent build separates explicit rate limits, plan limits and temporary usage lookup failures and has regression cases for nested errors. No automatic resend or paid fallback was added.

An earlier owner build on the A069 received a stream error mapped to `usage_unavailable` after one owner-initiated send. In this build that stream classification specifically means `subscription_sharing_usage_limit_exceeded`. The owner saw available usage in ChatGPT. [OpenAI recovery guidance](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery) allows for app-specific limits. No reset time was established. Live requests were paused. The T450H received the same APK.

### Two-phone retry on 23 December 2026

After the owner reported a reset, both phones retained sign-in, cancelled the exact fictional preview without saving and loaded models. Each owner-initiated send returned the stream classification `usage_unavailable` on that build, indicating `subscription_sharing_usage_limit_exceeded`. Neither test reached the saved reply stage. Main remained at 0.35 during the investigation.

### Browser return and quota investigation

Both phones completed a fresh browser return using their original registrations. The callback, identity verification, direct plan permissions and model list all succeeded. On the T450H, Chrome was visible again after Android ended the original instrumented process. This explained a return to the browser after testing. It does not establish that every browser login issue has the same cause. The new owner test script relaunches the owner journal after instrumentation. Both phones retained the connection and passed the live model check again in a fresh process. The private beta has no instrumentation.

Both phones passed the updated offline quota and protocol cases (85 actions and checks), simulated account recovery including the browser return intent (72) and journal question checks (83). Both resolved the return link to the owner package and passed the live configuration phase without inference. That phase checks an issued client ID, required scopes, a visible model list, the exact fictional preview and the four supported request fields. It does not measure remaining usage.

Earlier builds classified all HTTP 429 responses as plan limits. The fix distinguishes bare rate limiting, explicit plan exhaustion, usage lookup outages and unsupported requests. The earlier confirmed failures came from structured stream events, so the HTTP fix cannot account for those failures. On supported errors the preview can show a transient request ID for support. No provider message or request ID is copied to the journal or test output.

## Build checks

All 21 Node tests and 15 Java suites passed. Both phones passed the final offline quota-retry run with 85 checks and actions including the protocol cases. The private beta APK has no test runner and verified with Android v2 and v3 signatures using the local development key.

| APK | SHA-256 |
| --- | --- |
| Private beta | `CF5ACC376F33B0EC72FC8299DA43D1D364F3D3BFDCBA7B9B0C1031AD98DD04CC` |
| Offline QA | `E9A1F32BEC0344FDE3A021497A03FE6B510F737D41986A7B36BE42F1E76EBDB6` |
| Owner pilot | `5B830BB3846769194616890C09A0C7A47B239AA62A9337F87DC86AD427A73D6F` |

## Repeat safely

Build with `scripts/Build-Android.ps1 -OnboardingQA` and use LiveChecks in the isolated `start.journalqa` package. Start with a fresh sandbox for `first-day`, followed by `day-reopen`, `quota-retry` and `connection-recovery`. Never reset a real journal to run these checks.

Build `-OwnerPilot` separately. After installing it, use `./scripts/Test-AndroidOwner.ps1 -Serial $serial -Phase config` to verify a saved connection. The optional `reauth` phase requires one registered account and the owner completing browser sign-in. Both modes block generation. Use the same script for the following phases. Run OwnerPilot phase `live` in `owner036` only with available plan allowance. Check the fictional preview and send once. Require one newly saved, labelled reply. Run phase `reopen` to check the archive in a fresh process. Keep credentials, account identifiers, prompts and response text out of test reports.
