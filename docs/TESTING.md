# Test Enchiridion on Android

[Project overview](../README.md) · [Give feedback](https://github.com/jamiegolding101/Enchiridion-Public/issues/new?template=testing.yml)

**Android 0.99 · Build 67 · Android 8.0 or later**

Use a fresh emulator or a spare test device with made-up data. If you already have a test build from the organiser, [start with the offline check](#try-a-day-offline). There is no installer in GitHub Releases. The ZIP under **Code** contains source files and won’t install on a phone.

## Run on Android

1. Download and extract the source ZIP or clone the repository. Open the [android](../android/) folder in Android Studio. It contains `settings.gradle`.
2. In SDK Manager, install **Android SDK Platform 36**. Use **JDK 17** for Gradle. The project uses Android Gradle Plugin 8.10.1. There is no Gradle wrapper in this checkout, so select a local **Gradle 8.11.1** installation if prompted. Allow the first sync to download dependencies.
3. Choose the **app** module and the **debug** build variant. Select a fresh Android 8.0+ emulator or a spare test phone, then choose **Run**. Look for **Enchiridion (Test)**.

The debug build uses `au.equinoxsolstice.enchiridion.privatebeta`, which earlier test builds also used. **Stop if Android asks you to replace an existing journal or reports a signing mismatch.** Use another emulator. Uninstalling or clearing storage can erase entries.

With Gradle, the SDK and JDK already configured, you can also build from the repository root.

```sh
gradle -p android :app:assembleDebug
```

The expected output is `android/app/build/outputs/apk/debug/app-debug.apk`. This is a local development build. See the [project configuration](../android/app/build.gradle) and [Android’s compatibility table](https://developer.android.com/build/releases/agp-8-10-0-release-notes#compatibility).

## Try a day offline

Once the app is installed, switch the test device offline. The debug app has internet permission, but these steps need no network or account. Leave ChatGPT disconnected and skip sharing or exporting.

| Step | Expected result |
| --- | --- |
| Finish the tour or tap **Skip**. Under **Quick log**, use **Meal** to add toast and **Mood** to choose a rating. | Today’s page shows both logs. |
| Choose **Daily reflection → Free writing** and type “I spotted a blue kite.” | The status changes to **Saved on this phone**. |
| Close and reopen the app while still offline. | The breakfast, mood and sentence are on the same date. |
| Open **Menu → Search**, enter `kite` and tap **Find**. | Tapping the result opens the original entry. |
| In **Menu → Calendar**, open an unused date, then return to today. | Today stays marked. Simply opening a blank day leaves it empty. |

If a save warning appears, keep the screen open and tap the warning to retry. If entries go missing or you see someone else’s information, stop testing and keep the installation intact. Tell the organiser privately. Do not paste the contents into an issue.

## Give useful feedback

[Check existing issues](https://github.com/jamiegolding101/Enchiridion-Public/issues) first, then [open the testing form](https://github.com/jamiegolding101/Enchiridion-Public/issues/new?template=testing.yml). A short description of the first confusing step is useful even if the rest worked.

> **Example**
>
> Android 15 emulator, 0.99 (67), offline. I opened yesterday in Calendar, then returned to today. I expected to see the saved mood straight away. I had to close and reopen the app to see it. This happened twice.

Use only anonymous, fictional examples. Leave out names, email addresses, journal entries, health details, device IDs, screenshots, logs, backup files, passwords, PINs and recovery keys. Keep security reports and private incidents out of public issues.

## Other checks for developers

- **Backup and recovery** · The [device test record](QA-BACKUP-V1.md) distinguishes simulated checks from recovery on a second phone. Never rely on a test build for the only copy of a journal.
- **iPhone** · On a Mac with Xcode and XcodeGen, run `bash scripts/Check-iOS.sh --ui` from the repository root. See the [test script](../scripts/Check-iOS.sh) for details.
- **Practitioner inbox** · With Node.js 24, run `node --test tests/chatgpt-plan.test.mjs` from the repository root. This checks the inbox connection code with simulated responses. It makes no live ChatGPT requests.
