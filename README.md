<p align="center">
  <img src="docs/enchiridion.svg" width="88" height="88" alt="">
</p>

<h1 align="center">Enchiridion</h1>

<p align="center">
  An offline-first wellbeing journal by <strong>Equinox and Solstice Health and Wellness</strong>
</p>

<p align="center">
  <a href="docs/PROJECT-STATUS.md"><strong>Current project status</strong></a> ·
  <a href="docs/TESTING.md">Testing guide</a> ·
  <a href="https://github.com/jamiegolding101/Enchiridion-Public/issues/new?template=testing.yml">Give feedback</a> ·
  <a href="docs/ROADMAP-099.md">Roadmap</a> ·
  <a href="LICENSE">MIT licence</a>
</p>

Enchiridion opens to today’s page. Set a small goal, log a meal or a mood, and write as much or as little as you like. As the days add up, use **Insights** to explore questions like “How did my energy change after days when I exercised?” Open the dates behind a pattern to see what fits and what doesn’t.

## Android release status

<!-- android-release:start -->
> [!WARNING]
> **No production release yet.** Build 108 is for testing only. If you want a journal for everyday use, please wait. Do not enter personal information in a test build.
<!-- android-release:end -->

[Current project status](docs/PROJECT-STATUS.md) · [Volunteer testing information](docs/TESTING.md)

## Build 108 testing notes

In **Menu → Search**, choose **Last 7 days** or **Last 30 days**. The date range stays visible when you close the date controls. **Clear filters** keeps your search words. For long lists, you can change pages from either end of the results. Focus moves to the new range so you can see where you are.

## Try your first entry

If you are testing build 108 with fictional entries, [read the test guide](docs/TESTING.md) first.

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

The phone APK works offline and has no internet permission. In connected builds, optional ChatGPT requests share the selected information with OpenAI. Keep sharing off during this test.

## Development evidence from build 108

- **[Android](android/)** · [Build settings](android/app/build.gradle), [backup and recovery results](docs/QA-BACKUP-V1.md) and [what remains before 1.0](docs/PLAY-RELEASE-099.md). Recovery on a replacement phone still needs verification.
- **[iPhone](ios/)** · Swift source and [simulator checks](scripts/Check-iOS.sh). Physical-device testing and distribution are still pending.
- **[Practitioner tools](practitioner/)** · [Local demonstrations](docs/PRACTITIONER-HUB-092.md) use fictional records only.

Both repositories show the latest confirmed [public Android release](https://github.com/jamiegolding101/Enchiridion-Public/releases). Development builds and prereleases do not update the production status.

[Product vision](docs/PRODUCT-VISION.md) · [Testing guide](docs/TESTING.md) · [Earlier development notes](docs/DEVELOPMENT-NOTES.md)
