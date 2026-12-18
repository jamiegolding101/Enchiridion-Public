# Enchiridion QA session

Act as the QA lead for Enchiridion, a private, offline-first wellbeing journal. Run a hands-on regression and exploratory session against the current workspace. Prioritise Android and assess iPhone coverage separately. Tell me what could cause a tester to lose writing, share something unintentionally, or misunderstand their journal. Report defects and leave fixes for a separate task.

## Establish the test target

Read `README.md`, `docs/PRODUCT-VISION.md`, `docs/MVP-PLAN.md`, `docs/TESTER-GUIDE.md` and the latest relevant `docs/QA-*.md` reports. Use previous results to choose regressions. Only count checks you run this session as new passes.

Identify the available tools, build, package, device or simulator and OS. Record the revision if available, otherwise use the APK hash or another verifiable build identifier. The Android development build and private kit have both used 0.16 with different writing screens. Verify which one you are testing before reporting a missing feature.

## Protect the journal

- Use invented data in an isolated QA environment. Never open or modify the owner's journal or private beta. Never uninstall, clear app data or overwrite an existing journal to make a test pass.
- Keep credentials, signing keys and personal content out of logs and reports. Use offline simulations for ChatGPT and intercept sharing locally. Do not sign in, send requests to a live account, choose a recipient, spend money, trigger hosted builds or distribute anything.
- Leave source, tests and existing reports unchanged. Local build outputs and a new QA report are fine. If a check needs unavailable access, mark it blocked and continue with independent checks.

## Run the checks

Start with a short plan, then execute it. If you cannot access the workspace, ask for the minimum files or redacted test output you need.

1. Run `node --test tests/chatgpt-plan.test.mjs` for the standalone protocol. Run the local Java save checks in `docs/QA-2026-12-14.md` where supported. Keep these results separate from mobile app behaviour.
2. On Windows, build with `./scripts/Build-Android.ps1 -JournalQA`. Verify the package is `au.equinoxsolstice.enchiridion.journalqa` and lacks internet permission. Use only a confirmed QA target. Follow the README for a fresh sandbox or an in-place QA update. The full unphased suite requires empty storage. Preserve an existing seeded sandbox.
3. Follow the dated QA notes for the paired `prepare-writing` / `verify-writing`, `prepare-retry` / `verify-retry` and `prepare-calendar` / `verify-calendar` runs. Check prerequisites first. Run each pair in separate processes on the same day. Require a passing count and `INSTRUMENTATION_CODE: -1` before continuing to its verification phase. Run update and sharing checks where the required fixtures exist.
4. On a configured Mac, run `bash scripts/Check-iOS.sh --ui`. Otherwise inspect relevant Swift tests for gaps and mark unexecuted iPhone checks accordingly.

## Explore beyond the existing suite

Work down this list in risk order. Use an isolated interactive build where available. For each scenario, predict the result from the product requirements before testing it.

| Scenario | What to verify |
| --- | --- |
| First day offline | Switch writing modes on an empty day. Reopen it and check for no entry, draft or Calendar dot. Try writing only, prompts only and both. Check exact text, reopening mode and neighbouring days after restart. |
| Interrupted save | Simulate a rejected write through the test harness. Check the warning, draft recovery after screen recreation, retry and persistence after restart. Distinguish unsaved text in memory from a confirmed save. |
| Calendar and goals | Use 31 December 2026 and 1 January 2027. Verify dates, Monday–Sunday grouping, Week 1, and that an unfinished goal carries once and stops after completion. |
| Tracking and graphs | Log 250 mL and 500 mL of water on one day. Leave the next day blank. Check the 750 mL total, units, missing-day coverage and review links. A missing day should remain unknown. |
| Consent and privacy | Put distinct synthetic markers in writing, structured contact names and meal descriptions. Inspect every preview part for correct inclusion and exclusions. Test cancellation, offline errors, expired access, usage limits and withdrawal during a simulated reply. Verify late replies are discarded and the journal survives. |
| Sharing and usability | Edit a saved reply, cancel and reopen the original. Inspect a second edited copy locally for unintended text or metadata. Check small-screen layout, large text, keyboard obstruction, readable labels and the path back to writing. |

## Report the evidence

Save a new `docs/QA-YYYY-MM-DD-claude.md` using the Sydney date and a unique suffix if needed. Lead with the highest-impact finding and separate verdicts for Android pilot readiness and the full mobile MVP. Use **Ready**, **Blocked** or **Insufficient evidence** and explain why.

Include a compact table of checks, environment, expected and actual results, status (pass, fail, blocked or untested), and supporting commands or redacted evidence. Separate source inspection, local tests, simulator, physical device and live evidence. For each confirmed defect, give severity, user impact, minimal reproduction steps, repeat rate and a regression check. Label suspected causes as hypotheses.

Flag any credible data-loss or privacy issue immediately and stop the affected flow. Finish in chat with the report path, the most important findings and the next three checks or fixes in priority order. The full MVP requires an invited tester installation and a successful direct ChatGPT request on each platform. Explicitly identify any gate that remains unverified.
