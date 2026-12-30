<p align="center">
  <img src="docs/enchiridion.svg" width="88" height="88" alt="">
</p>

<h1 align="center">Enchiridion</h1>

<p align="center">
  An offline-first wellbeing journal by <strong>Equinox and Solstice Health and Wellness</strong>
</p>

<p align="center">
  <a href="docs/TESTING.md"><strong>Start testing</strong></a> ·
  <a href="https://github.com/jamiegolding101/Enchiridion-Public/issues/new?template=testing.yml">Give feedback</a> ·
  <a href="docs/ROADMAP-099.md">Roadmap</a> ·
  <a href="LICENSE">MIT licence</a>
</p>

Enchiridion opens to today’s page. Set a small goal, log a meal or a mood, and write as much or as little as you like. As the days add up, use **Insights** to explore questions like “How did my energy change after days when I exercised?” Open the dates behind a pattern to see what fits and what doesn’t.

> [!IMPORTANT]
> **Android 0.99 · Build 108**
>
> [Build the app for manual testing](docs/TESTING.md#run-on-android) or [download the offline test APK](https://github.com/jamiegolding101/Enchiridion-Public/releases/tag/android-0.99-108). The APK runs automated checks through ADB and **has no launcher icon**. Use fictional entries on a fresh emulator or spare test device.

## What changed in search

In **Menu → Search**, choose **Last 7 days** or **Last 30 days**. The date range stays visible when you close the date controls. **Clear filters** keeps your search words. For long lists, you can change pages from either end of the results. Focus moves to the new range so you can see where you are.

## Try your first entry

[Build the Android app](docs/TESTING.md#run-on-android) for manual testing. The [offline APK instructions](docs/TESTING.md#run-the-offline-test-apk) cover automated testing. You can do this whole check offline, without signing in.

1. In **Quick log**, record a pretend breakfast and choose a mood.
2. In **Daily reflection → Free writing**, type “I spotted a blue kite.” Wait for **Saved on this phone**.
3. Close and reopen the app. Look for all three items on the same day, then try **Menu → Search** and find `kite`.

If something was confusing, [tell us where you got stuck](https://github.com/jamiegolding101/Enchiridion-Public/issues/new?template=testing.yml). Treat GitHub issues as public. Leave out journal text, names, health information, screenshots, logs, backups and credentials.

## What else can I test?

| Try this | What to look for |
| --- | --- |
| **Calendar and reviews** | Open another date, return to today and check the weekly totals. A missing log should stay distinct from a recorded zero. |
| **Goals and milestones** | Leave a goal unfinished and check the next day. Add a milestone and find its star on the calendar. |
| **Appointment drafts** | Prepare a fictional report, save a draft and edit the original entry. The saved draft should keep its original wording. |

Daily writing and reviews work offline. ChatGPT is optional. Sending a request shares the selected information with OpenAI. Leave connected services and sharing off for this test.

## Project status

- **[Android](android/)** · [Build settings](android/app/build.gradle), [backup and recovery results](docs/QA-BACKUP-V1.md) and [what remains before 1.0](docs/PLAY-RELEASE-099.md). Recovery on a replacement phone still needs verification.
- **[iPhone](ios/)** · Swift source and [simulator checks](scripts/Check-iOS.sh). Physical-device testing and distribution are still pending.
- **[Practitioner tools](practitioner/)** · [Local demonstrations](docs/PRACTITIONER-HUB-092.md) use fictional records only.

The [public repository](https://github.com/jamiegolding101/Enchiridion-Public) updates automatically after privacy checks pass on `main`. Each public update can include several development commits.

[Product vision](docs/PRODUCT-VISION.md) · [Testing guide](docs/TESTING.md) · [Earlier development notes](docs/DEVELOPMENT-NOTES.md)
