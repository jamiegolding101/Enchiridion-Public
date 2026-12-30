# Enchiridion project status

<!-- android-release:start -->
> [!WARNING]
> **No production release yet.** Build 108 is for testing only. If you want a journal for everyday use, please wait. Do not enter personal information in a test build.
<!-- android-release:end -->

The section above follows published production releases. Check the linked release source for its exact code. [Build settings on this branch](../android/app/build.gradle) describe the checkout, which can differ from the release or an installed copy.

## Historical testing record · 31 December 2026

**Android 0.99 · Build 108 · TEST ONLY.** This record describes the prerelease and remains separate from current release status. [Volunteer testing guide](TESTING.md).

| App | How it opens | What the number means |
| --- | --- | --- |
| Enchiridion (Offline 0.99) · test only | Tap the icon after installation. No computer or ADB required. | Build 108 for hands-on testing. The package ends in `.offlinepilot`. It has its own journal, no internet permission and no scheduled backups. |
| Automated test companion | An automated test starts it through ADB. There is no icon. | Build 108 for automated checks. The package ends in `.personal.journalqa`. |
| Owner | Existing private installation | The last verified Owner update was build 106. Neither download above upgrades Owner or carries its entries across. |
| Commercial review candidate | Historical reference | Build 67 belongs to the [earlier release review](PLAY-RELEASE-099.md). Its packaging results apply to that candidate. |

[Installation and testing instructions](TESTING.md) · [Android source for build 108](https://github.com/jamiegolding101/Enchiridion-Public/tree/android-0.99-108/android)

## What changed and what passed

Journal search now shows the active date range with the date controls closed. The 7-day and 30-day shortcuts include today. Clearing filters keeps the words. On long lists, page controls appear at both ends and focus moves to the new range.

The companion completed six automated runs on a test phone using fictional entries. The table counts individual checks and actions. The 200% setting applied only to the activity being tested.

| Scenario | 150% text | 200% text |
| --- | ---: | ---: |
| Date filters and navigation through 43 matches | 150 | 150 |
| Journal flow | 128 | 174 |
| Mixed results | 40 | 40 |
| **Total** | **318** | **364** |

All 30 Android host test suites also passed. For the tap-to-open APK, the signature, package, version and launcher were checked in the compiled file. A separate on-device launch and save/reopen check is still pending.

## Open work recorded at build 108

**At this checkpoint, production launch was on hold.** Only milestone 0.32 had been accepted as complete. The Android version number tracks development and does not imply that every earlier milestone has been accepted.

- **Next Android checks** — Open the phone APK, save a fictional entry and reopen it. Check spoken feedback on long search results, the physical screen lock during PDF preparation and external PDF handoff.
- **Recovery** — A previous encrypted backup restored in a separate test app. Unattended cloud sync and independent replacement-phone recovery still need verification. The offline pilot cannot establish scheduled backup behaviour.
- **Independent testing** — Invited Android beta testing, physical iPhone testing and independent practitioner trials remain open. The practitioner examples use fictional data.
- **Release** — Production signing, independent security and privacy review, Australian compliance review and distribution approval remain open.

Use the [roadmap](ROADMAP-099.md) for individual milestones. The [development notes](DEVELOPMENT-NOTES.md) preserve historical instructions. Recheck the current branch, build settings and test evidence before starting new work.
