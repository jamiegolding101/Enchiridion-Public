package au.equinoxsolstice.enchiridion.dev;

import static au.equinoxsolstice.enchiridion.dev.JournalData.Period;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import java.time.*;

public final class JournalReminders extends BroadcastReceiver {
    static final String OPEN = "au.equinoxsolstice.enchiridion.OPEN_REVIEW";
    private static final String ALARM = "au.equinoxsolstice.enchiridion.REVIEW_ALARM";
    private static final String CHANNEL = "journal_reminders";
    private static final int BASE_ID = 410;

    // Android can block all alerts or just the Journal reminders category.
    enum Delivery { AVAILABLE, APP_OFF, REMINDERS_OFF }

    static Delivery delivery(boolean appEnabled, boolean remindersBlocked) {
        if (!appEnabled) return Delivery.APP_OFF;
        return remindersBlocked ? Delivery.REMINDERS_OFF : Delivery.AVAILABLE;
    }

    static Delivery delivery(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        // Android creates the channel on first delivery. Its absence is normal.
        boolean blocked = channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
        return delivery(manager.areNotificationsEnabled(), blocked);
    }

    static Intent notificationSettings(Context context) {
        boolean category = delivery(context) == Delivery.REMINDERS_OFF;
        Intent intent = new Intent(category ? android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
            : android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        intent.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        if (category) intent.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL);
        return intent;
    }

    // This summary is only for the open settings form. Never include these
    // labels in the generic notification shown outside the journal.
    static final class Preview {
        private final ZonedDateTime now;
        private final java.util.List<String> labels = new java.util.ArrayList<>();
        private ZonedDateTime earliest;
        private String expired;

        Preview(ZonedDateTime now) {
            this.now = now;
        }

        void include(String label, ZonedDateTime candidate) {
            if (!candidate.isAfter(now)) {
                if (expired == null) expired = label;
                return;
            }
            if (earliest == null || candidate.isBefore(earliest)) {
                earliest = candidate;
                labels.clear();
            }
            if (candidate.isEqual(earliest)) labels.add(label);
        }

        boolean hasUpcoming() {
            return earliest != null;
        }

        String text(Delivery delivery, java.time.format.DateTimeFormatter clock) {
            if (expired != null) return expired + " needs a future date and time.";
            if (earliest == null) return "Reminders are off.";
            String title = labels.size() == 1 ? "Next reminder" : "Next reminders";
            if (delivery != Delivery.AVAILABLE) title = "Scheduled";
            String day = earliest.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM yyyy"));
            String pause = delivery == Delivery.AVAILABLE ? "" : "\nDelivery is off in Android.";
            return title + " · " + String.join(", ", labels) + "\n" + day + " at " + earliest.format(clock) + pause;
        }
    }

    static String saveMessage(Delivery delivery) {
        if (delivery == Delivery.REMINDERS_OFF) return "Schedule saved. The Journal reminders category is off.";
        if (delivery == Delivery.APP_OFF) return "Schedule saved. Android notifications are off for this app.";
        return "Reminders saved.";
    }

    enum Once {
        CHANGE("Change check-in"), APPOINTMENT("Appointment preparation");
        final String label;
        Once(String label) { this.label = label; }
        String key() { return "once/" + name(); }
        int id() { return 430 + ordinal(); }

        LocalDateTime read(SharedPreferences settings) {
            String value = settings.getString(key(), null);
            return value == null ? null : LocalDateTime.parse(value);
        }

        PendingIntent alarm(Context context, LocalDateTime due) {
            Intent intent = new Intent(context, JournalReminders.class).setAction(ALARM).putExtra("once", name());
            if (due != null) intent.putExtra("due", due.toString());
            return PendingIntent.getBroadcast(context, id(), intent, PendingIntent.FLAG_IMMUTABLE |
                (due == null ? PendingIntent.FLAG_NO_CREATE : PendingIntent.FLAG_CANCEL_CURRENT));
        }

        void schedule(Context context, boolean replace) {
            SharedPreferences settings = new JournalData(context).settings;
            LocalDateTime due = read(settings);
            PendingIntent old = alarm(context, null);
            if (old != null && !replace && due != null) return;
            AlarmManager manager = context.getSystemService(AlarmManager.class);
            if (old != null) { manager.cancel(old); old.cancel(); }
            if (due == null) return;
            ZonedDateTime when = due.atZone(ZoneId.systemDefault());
            if (!ZonedDateTime.now().isBefore(when.plusDays(1))) {
                settings.edit().remove(key()).apply();
                return;
            }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when.toInstant().toEpochMilli(), alarm(context, due));
        }

        void receive(Context context, Intent intent) {
            SharedPreferences settings = new JournalData(context).settings;
            LocalDateTime due = read(settings);
            if (due == null || !due.toString().equals(intent.getStringExtra("due"))) return;
            ZonedDateTime now = ZonedDateTime.now(), when = due.atZone(now.getZone());
            if (when.isAfter(now)) { schedule(context, true); return; }
            if (!settings.edit().remove(key()).commit()) return;
            if (withinDeliveryWindow(when, now)) notifyLocal(context, id(), Period.DAY, now.toLocalDate().toString(), name());
        }
    }

    static boolean enabled(Context context, Period period) {
        return new JournalData(context).settings.getBoolean("reminder/" + period.name(), false);
    }

    static LocalTime time(Context context) {
        return LocalTime.parse(new JournalData(context).settings.getString("reminderTime", "19:00"));
    }

    static ZonedDateTime next(Period period, ZonedDateTime now, LocalTime time) {
        LocalDate today = now.toLocalDate();
        LocalDate end = period.shift(today, 1).minusDays(1);
        ZonedDateTime next = end.atTime(time).atZone(now.getZone());
        if (!next.isAfter(now)) {
            end = period.shift(today, 2).minusDays(1);
            next = end.atTime(time).atZone(now.getZone());
        }
        return next;
    }

    private static PendingIntent operation(Context context, Period period, int flags, LocalDate day) {
        Intent intent = new Intent(context, JournalReminders.class).setAction(ALARM)
            .putExtra("period", period.name());
        if (day != null) intent.putExtra("date", day.toString());
        return PendingIntent.getBroadcast(context, BASE_ID + period.ordinal(), intent, PendingIntent.FLAG_IMMUTABLE | flags);
    }

    static void ensureScheduled(Context context) {
        for (Once item : Once.values()) item.schedule(context, false);
        for (Period period : Period.values()) {
            if (enabled(context, period) && operation(context, period, PendingIntent.FLAG_NO_CREATE, null) == null) {
                schedule(context, period);
            }
        }
    }

    static void reschedule(Context context) {
        for (Once item : Once.values()) item.schedule(context, true);
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        for (Period period : Period.values()) {
            PendingIntent old = operation(context, period, PendingIntent.FLAG_NO_CREATE, null);
            if (old != null) {
                alarms.cancel(old);
                old.cancel();
            }
            if (enabled(context, period)) schedule(context, period);
        }
    }

    private static void schedule(Context context, Period period) {
        ZonedDateTime next = next(period, ZonedDateTime.now(), time(context));
        PendingIntent operation = operation(context, period, PendingIntent.FLAG_UPDATE_CURRENT, next.toLocalDate());
        context.getSystemService(AlarmManager.class)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), operation);
    }

    // One-off and repeating alerts share the same expiry at the next local day and time.
    static boolean withinDeliveryWindow(ZonedDateTime due, ZonedDateTime now) {
        // Counting backwards from now can select the second occurrence of a
        // repeated hour and expire a first-occurrence alert too early.
        return !due.isAfter(now) && now.isBefore(due.plusDays(1));
    }

    // A queued alarm can arrive after a clock change or a new reminder time.
    // Only the latest eligible local occurrence may produce a notification.
    static boolean dueNow(Period period, String date, LocalTime time, ZonedDateTime now) {
        if (date == null) return false;
        try {
            LocalDate day = LocalDate.parse(date);
            if (!day.equals(period.shift(day, 1).minusDays(1))) return false;
            ZonedDateTime due = day.atTime(time).atZone(now.getZone());
            // A gap may shift today's alarm. Tomorrow returns to the chosen
            // wall time, so an old alert must expire before that next alarm.
            ZonedDateTime cutoff = day.plusDays(1).atTime(time).atZone(now.getZone());
            return !due.isAfter(now) && now.isBefore(cutoff);
        } catch (DateTimeException invalidDate) {
            return false;
        }
    }

    static void settingsChanged(Context context) {
        // Cancelling an alarm alone leaves its old notification in the tray.
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        for (Period period : Period.values()) {
            // A changed time also invalidates a previously delivered notification.
            notifications.cancel(BASE_ID + period.ordinal());
        }
        for (Once item : Once.values()) notifications.cancel(item.id());
        reschedule(context);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!ALARM.equals(intent.getAction())) { reschedule(context); return; }
        if (intent.hasExtra("once")) {
            Once.valueOf(intent.getStringExtra("once")).receive(context, intent);
            return;
        }
        Period period = Period.valueOf(intent.getStringExtra("period"));
        if (!enabled(context, period)) return;
        schedule(context, period);
        String date = intent.getStringExtra("date");
        if (dueNow(period, date, time(context), ZonedDateTime.now())) {
            notifyLocal(context, BASE_ID + period.ordinal(), period, date, null);
        }
    }

    private static void notifyLocal(Context context, int id, Period period, String date, String once) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
            CHANNEL, "Journal reminders", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(context, JournalActivity.class).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("period", period.name()).putExtra("date", date).putExtra("once", once);
        PendingIntent destination = PendingIntent.getActivity(context, id, open,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.reminder_icon)
            .setContentTitle("Enchiridion")
            .setContentText("You have a reminder.")
            .setContentIntent(destination).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET).build();
        notifications.notify(id, notification);
    }
}
