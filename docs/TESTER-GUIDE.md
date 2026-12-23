# Enchiridion 0.41 | Android development candidate

This guide covers the full owner build. For the uncoached offline trial, use only the [pilot task card](OFFLINE-PILOT.md).

## Try the first day offline

Follow the five tour screens or choose **Skip**. Replay them from **Menu → App tour**. Log a made-up breakfast with **Meal**, select a mood with **Mood** and write a sentence in **What’s on my mind?**. Close and reopen the app. Check that all three entries are still on the same day.

Open **Insights → Discoveries** after logging several days. A single day may have too little information for a comparison. **Menu → Help and troubleshooting** explains where to look and how to recover from connection problems. ChatGPT is optional.

## Explore a longer history

Open **Insights**, select **All** and a tracker, then **Year by year**. A zero counts as a recorded day. Days without readings are left out of the average. Check the dates because the earliest and latest year may be partial. Years without journal entries appear as gaps.

**Explore** a year and tap **Monthly chart**. Choose a month to see dated values. Open a comparison for its two groups, medians and exceptions. An exception can include a tie. Each year uses its own groups. A repeated direction alone cannot explain why something changed. **Milestone weeks** compares seven days on either side without counting the milestone day. It can cross a calendar-year boundary.

**Choose free writing** lets you tick dates and read them locally. In the owner build, **Ask about this year** starts with just the selected tracker’s date range, average and coverage. Check the tracker name for personal details. Adding the preceding recorded year’s figures does not add earlier writing. To include checked passages, also turn on **Include selected free writing**. Read **Preview exact text** before sending. No milestone fields are added. A follow-up starts with the previous question and reply and can therefore repeat information from them. Selecting all daily entries in the general question form requires confirmation.

## Set a reminder

In **Menu → Journal reminders**, choose the reviews to repeat and set their shared local time. For a single alert, select **Change check-in** or **Appointment preparation**, then tap its date and time. Pick a future time and choose **Save reminders**. Uncheck an item and save to cancel it. Allow notifications if you want the alerts. Android can delay delivery.

A generic alert opens the selected review, Milestones or the appointment form after unlock. It never generates a summary, saves a report or sends anything. A saved report is a local draft. Review it separately before choosing to share.

## Prepare for an appointment (Android)

Use **Menu → Prepare for appointment**. Enter the practitioner type, purpose and your priorities. Choose only the trackers you want, or none. The default is the last 30 days including today. Choose an inclusive custom range of up to 366 days. Select a previous visit for a comparison shortcut, or enable the preceding equal-period comparison. Reset to the last 30 days at any time. Missing days do not count towards averages. Meal and snack counts, socialising and custom trackers can also be selected; names of custom trackers may be sensitive.

Tap **Review report** and edit the temporary copy. **Preview dated evidence** displays selected measurements locally without including them automatically in the outgoing copy. **Save draft** stores this reviewed snapshot separately; reopen, edit or delete it via **Menu → Report drafts**. No journal writing, tracker notes or AI replies are added. Anything you type here can be shared. Cancel the preview to return to the form; cancelling the form discards it. **Choose app** hands the edited text to Android and closes the form, even if you cancel in the chooser. Use an agreed secure channel and check the recipient. This is plain text, not a protected PDF or revocable link.


Use made-up entries while testing. Your journal is stored on this device. Removing the app or clearing its data can lose your writing. Sharing one summary does not back up your journal.

## Protect the journal on this phone

Open **Menu → App lock**. Choose **Use phone screen lock** or **Set journal PIN**. Enter the same 6–12 digits twice for a separate PIN. Android asks for your screen lock before changing privacy settings. Keep the journal PIN safe. Once set, it replaces the phone screen lock for journal unlock. If you forget it and cannot use an enabled biometric, there is no in-app PIN reset.

- With app lock on, choose **Enable biometrics** if Android supports it. **Use biometrics** opens Android’s prompt. You can cancel and use your journal PIN or, when no PIN is set, the phone screen lock.
- Five consecutive incorrect PIN attempts start a 30-second wait. Further failures extend the wait up to 15 minutes. On slower phones keep the app open while it checks the PIN.
- Choose **Lock after…** to set 30 seconds, 1 minute, 2 minutes, 5 minutes or 15 minutes. The initial setting is 5 minutes. The journal hides when you switch apps and locks immediately by default. **Use timer when switching apps** lets you return until the current inactivity deadline. **Lock Journal** locks immediately.
- The lock controls access in the app. It does not encrypt the journal database. Manual backup files use a separate password and recovery key. PIN, biometric and lock preferences stay on the original device. Configure app lock again after changing phones.

## Check a backup safely (Android)

Use **Menu → Backup & recovery → Create encrypted backup** for a manual copy. Keep the file somewhere safe off the phone. Keep its recovery key separately. The password or that file’s recovery key can open it. Label the recovery key with the suggested unique filename and store it somewhere accessible without your phone. Losing both can make it unreadable. Use 0.33 or later to restore a file containing report drafts.

### Try automatic backups with fictional data

In **Backup & recovery**, choose **Set up automatic backups**. Confirm your screen lock and create two new files in your private cloud folder using Android’s picker. Choose a provider that supports ongoing read and write access. Local folders keep the copies on this phone. Cancelling may leave empty files. The offline trial omits automatic backups.

Write down the recovery key and the pair’s eight-character label separately from the files. Re-enter the full key and enter your new password twice. **Turn on and back up now** authorises future copies of the same journal categories, including new entries. One password and key apply to both files. The phone stores protected unlock details so scheduled copies can run in the background.

Android schedules a daily attempt when connected, including on mobile data. Check **Last file checked** for A or B. Check the provider separately on a second device to confirm sync. If the warning persists, save a manual copy first. Verify space, access and connectivity. If either file was changed or damaged, keep both files and set up a fresh pair. Turning backups off leaves existing files in place.

### Check and restore a copy

To check a file, select **Check or restore a backup**, verify the password, then choose **Verify with recovery key** to also check your stored key. You can start with the recovery key instead. The app reports both as verified only for identical file contents. Read the date and counts, then choose **Done**. A failed unlock can be retried. Checking does not change your entries. If a write is unconfirmed, preserve earlier copies and create a new backup in a location with space. Never clear a working journal to test a restore.

The preview compares entries and reviews, journal drafts, report drafts, tracker settings and saved summaries. It lists categories without showing your writing.

- **Everything matches.** Choose **Done**. After a restore, restart the app and check the same file again.
- **Data is missing.** On a separate, empty test journal, check the categories and choose **Restore on this phone**. You can still cancel at the confirmation. Editing pauses during the restore.
- **Data differs.** Restore is blocked to protect existing records. Use a fresh test journal. Never delete existing data to get past this warning.

Keep Enchiridion open during long checks. If you see **Restore incomplete**, keep the file. Some records may already be there. Retry with the same file before adding new entries. Report any problems without sending the journal, password or recovery key.

## Install or update

**Android 8 or later.** Confirm the package came from the person who invited you. Open the supplied APK and follow Android’s installation prompts if you trust the source. The icon says **Enchiridion (Test)**. For updates, keep the existing app installed. If Android blocks installation or reports a conflict, stop and tell the organiser the exact message. Keep Play Protect on. [Android guidance on app sources](https://support.google.com/android/answer/9457058?hl=en)

**iPhone running iOS 16 or later, once invited.** The Android package cannot install on iPhone. Use the separate [TestFlight invitation](https://testflight.apple.com/) provided by the organiser when an iPhone build is available.

If you updated, first reopen an earlier test entry and check its writing and trackers. If you see **Save failed**, keep the page open and tap the warning to retry. Wait for **Saved on this phone** before leaving. Unsaved changes can be lost if the app closes.

If you see **Editing paused**, the app couldn’t read that entry or its draft. Tap **Try reading again**. If the warning stays, leave both copies in place, open another day and tell the organiser which step failed. Some charts and summaries may be unavailable for that period.

## Try the journal offline

1. Open **Today**. In **Goals and intentions**, write a made-up intention and add a daily goal called “Take a sketchbook”.
2. Scroll to **Quick log**. With the default trackers, **Meal** and **Mood** should come first within that section. Log a made-up breakfast, a mood of 4 out of 5 and 250 mL or 0.25 L of water.
3. Scroll to **Daily reflection**. Choose **Free writing** and write “I went for a short walk”. Switch to **Prompts**, answer one question and switch back. Your sentence should still be there. You can skip any question. Close and reopen the app offline. Check your intention, goal, all three logs and both writing views.
4. Visit the next day and mark the goal complete. It should disappear from the following day. Return to today.
5. Open **Menu → Weekly**. Check that water is counted once. Visit **Calendar** and verify that reading an empty day leaves it empty.
6. Open **Menu → Monthly**. Find the water chart. Each week should show how many days you logged water. If you only logged water today, the average for that week should be 250 mL or 0.25 L.

## Explore Insights offline

Tap **Insights**. Choose a tracker and try **Last 7 days only**. The chart ends on the selected day or at the end of the selected review period, up to today. A dash means no log. A recorded zero counts.

With the relevant trackers enabled, try **Compare sleep & energy** or **Compare exercise & mood**. Only dates with both logs count. Look for the matching dates and any exceptions. With fewer than three days in either group, the app explains why it needs more records. These comparisons cannot establish cause.

## Try sharing without connecting an account

1. Open **Menu → AI summaries**. Read the consent message. You can decline and keep using the journal.
2. If you enable summaries, select **Add ChatGPT reply**. Save the made-up text “Walking felt easier on Tuesday. Remove this sentence.”
3. Open **View summary → Share summary**. On iPhone use the share icon. Delete the second sentence from the editable copy.
4. Tap **Cancel**. Both sentences should still be in the original. Reopen **Share summary**, edit the copy again, and select **Choose app**.
5. For this test, dismiss the phone’s share sheet without selecting an app or person. The saved reply should be unchanged.

For a real appointment, check the summary for mistakes and remove sensitive details. Use a method your healthcare professional accepts and confirm the recipient before sending. The editable copy includes the selected reply and available dates. A reply can repeat details from your writing. Once another app or person receives a copy, Enchiridion cannot recall it.

## Optional direct ChatGPT test for the owner

External ChatGPT testing is on hold. On Android 0.41, enable **AI summaries** and connect through the browser. Return to **AI summaries → Try a fictional example → Preview exact text**. Check the example, then close it without sending. Reopen the example, load models and check **Manage usage**. Loading the model list does not check your balance. Only send if you can use your existing allowance without spending. After a completed reply, restart the app and open **Menu → AI summaries → View summary**. Confirm the fictional label remains visible. An unsuccessful request can still use your allowance.

Each Send authorises one analysis, including any parts shown in its preview. After 15 minutes, close the preview and check a fresh one. Cancel stops further requests but cannot recall a part already sent. If generation fails, the last completed reply stays available. Withdrawing AI consent deliberately removes saved replies.

### Optional custom preview

Use only an account you control. Check plan limits and credit settings in ChatGPT before sending. If the app asks for payment, stop. Do not send sign-in codes, passwords, links from the address bar, screenshots of private material or journal text to the organiser.

1. Open **Menu → AI summaries**. Choose **Connect ChatGPT** on Android or **Continue with ChatGPT** on iPhone. Finish browser sign-in and return to the app.
2. If **Entire journal** opens, choose **Saved summaries & options**. Leave daily writing and full history off. Select **Generate insights**. Check the preview for the made-up water log. Private writing should be excluded.
3. If the preview contains only test data, tap **Load ChatGPT models**, select a model and choose **Send to ChatGPT** once. This shares the preview with OpenAI and uses your account’s allowance.
4. Reopen the saved reply and check its dates. Confirm **Share summary** gives you an editable copy. Cancel without sending.

After **Continue with ChatGPT**, use **Return to Enchiridion** or Recent apps and unlock the journal if prompted. The app shows **Finishing sign-in** while verifying the connection. If the browser repeats login, return to Enchiridion and check the connection before trying again. Opening **Manage usage** can require a separate browser sign-in. Check the same account and any weekly Enchiridion limit under **App limits**.

If ChatGPT restricts access, stop the test and tell the organiser whether it happened while loading models or sending. You can keep journaling offline. For a usage limit, choose **Manage usage** to check your allowance without sending another request.

If your connection drops, retry from the preview. If asked to **Sign in again**, check the selected model after returning. Signing in leaves sending up to you. Retrying a long review starts again from the first part and may use more of your allowance.

## Check the whole journal

Before withdrawing consent, add a made-up day more than 30 days ago and write a weekly reflection. From the journal, tap **Insights → AI summaries**. With a connected account, the date range should include the older day. Check the number of recorded days and reviews, then expand **Preview exact text**. Look for the older day, today’s writing and the weekly reflection. Check each part if there is more than one.

**Send entire journal** shares the records through today with OpenAI, including private writing, goals, reviews and supported habit data. Structured contact names and meal descriptions stay out, but anything you type into your writing may be included. For a long journal the preview shows how many plan requests are needed to analyse and combine the parts. Only send if you are comfortable with all of them and every entry is made up. You can cancel to stop further requests. Cancellation cannot recall what has already been sent.

Use **Insights → AI summaries → View latest summary** to read the saved result without sending another request. For more control, **Menu → AI summaries** opens the custom selection.

## Report a problem

Tell the organiser the app version, phone model, operating system version, step, expected result and what happened. Include only non-sensitive error text. Avoid including personal entries or account information.

## Finish the test

Only in a test-only journal, choose **Menu → AI summaries → Withdraw AI consent**. This disconnects accounts and deletes all saved summaries in Enchiridion. Check that saved summaries are gone and the made-up journal entry still opens. Use ChatGPT Settings to manage information already sent to OpenAI.

Use **passed**, **failed** or **skipped** for each item below. Never include a journal entry, generated reply, sign-in link, email address or patient information.

- App version, phone model and operating system
- New installation or update with existing entries preserved
- Daily order of goals and intentions, trackers, then reflection; Meal and Mood lead Quick log; intention, goal, both writing views and all three logs preserved after an offline restart
- Goal carryover, calendar, weekly review and monthly logged-day counts
- ChatGPT sign-in, visible account and model
- Direct reply saved and reopened after restart
- Older entry and weekly review visible in the whole-journal preview
- Edited share copy cancelled with original reply unchanged
- Consent withdrawn with original journal intact
