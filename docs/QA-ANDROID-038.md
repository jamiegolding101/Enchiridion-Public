# Android 0.38 (47) verification

23 December 2026 · Private Android development

## What to check

**Insights → All → Year by year** uses the selected tracker and ends on the selected day or review cutoff. Averages weight logged days equally. The first year starts on the first recorded day. The last year can end partway through a month. Missing days stay out of the average. A year with no journal entries appears as a gap. A recorded year with no usable readings for a comparison is marked insufficient.

Annual comparisons split input groups within each year using the existing discovery thresholds. Both dates in a pair must be inside the year. A next-day pair spanning New Year can appear in the full-range result but is excluded from the two annual comparisons. Group thresholds can change, so counts of higher and lower years do not represent a pooled effect or establish cause.

Milestone weeks can extend into another year inside the available history. The comparison excludes the milestone day. Milestone fields never enter the new question path. A passage that the user selects can itself contain sensitive information.

## Synthetic evidence

The host fixture used exercise logs of 0, 0, 0, 30, 30 and 30 minutes. Next-day energy scores were 3, 4, 9, 6, 7 and 8. The group medians were 4 and 7, with a counterexample of 9 after zero minutes versus 6 after 30 minutes. Three years had higher medians after more exercise, one reversed direction and one had insufficient evidence. A wholly empty year did not count toward the comparison.

In the device fixture, 2024 averaged 15 minutes over six logged days. Three actual zeroes counted and 360 missing days did not. The host tests also checked partial months, the leap day, empty months, future exclusions, a missing tracker and the year boundary.

## Physical devices

Both the A069 (Android 17) and T450H (Android 15) upgraded the isolated 0.37 journal sandbox to 0.38 in place. Original install times and checksums of the journal, settings, privacy and AI preference files were unchanged at upgrade. The synthetic meal, mood and writing reopened.

| Offline instrumentation phase | Checks and actions per phone |
| --- | ---: |
| Year history, monthly bars, exceptions, milestone dates and consent | 110 |
| Insight windows | 65 |
| Discoveries | 61 |
| Ask My Journal | 83 |
| Quota, cancellation and withdrawal | 93 |
| Connection recovery | 72 |
| Reopen daily entry | 14 |
| Manual lock | 22 |
| Appointment report | 83 |

The new year-history test previews 2024 alone, adds 2023 and a chosen 2024 passage, then deselects 2023. A simulated provider receives exactly the last preview once. Other writing, milestone titles and the declined year are absent. Follow-up starts with the preceding exchange alone. Declining all-history expansion preserves the shorter range. No real journal text is used.

Both devices also ran the separate offline pilot QA build. The journal reopened before and after 58 annual history checks. The test read selected writing locally, verified the monthly chart, comparison evidence and milestone week, and checked that AI controls were absent. The packaged offline APK passed signature, manifest, checksum and ZIP checks.

The owner test apps upgraded in place on both devices. Their previous fictional replies reopened and their original ChatGPT connections loaded models. The A069 disconnected from USB before its live test began. The runner now reports a device connection failure separately from a missing owner app.

After reconnecting the A069, both owner apps passed the live and reopen phases. Each used the fixed fictional exercise and next-day energy example. The owner pressed Send once per phone. Each archive gained one labelled reply without the outgoing prompt, and the newest reply reopened in a fresh process. No fresh sign-in was needed. The annual selection and declined-history tests used the simulated provider only.

All 21 Node tests and 16 Java suites passed, including 14 assertions in YearHistoryChecks. The independent [invited trial](ROADMAP-V1.md) remains open. No external distribution is implied.

## Build fingerprints

| APK | SHA-256 |
| --- | --- |
| Private beta | `FD8775E6B7BADC6B0786221AB5A2E03F904E8546B0E38FC7292EE6A64AF3CA4B` |
| Owner | `518BE382B5F77880BAA356FAFB072D4D7362CF005A8932AE16CE98DB0ABA8B45` |
| Upgraded journal sandbox | `AB6BD5B58572014296823720694C72BBCFAFB3AE45E62F615543E5B57AD1E305` |
| Offline pilot QA | `1EE7EBAF35D59FF606126F3A0B06AD0534753800C410EB90E684752BD97E434A` |
| Offline pilot | `F7625DE8FC7871B95E1B1C29B71B5F235A85797E0798360E05DDEA993DA5721B` |
