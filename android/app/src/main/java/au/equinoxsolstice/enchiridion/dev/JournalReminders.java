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
            if (when.isBefore(ZonedDateTime.now().minusDays(1))) {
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
            if (!when.isBefore(now.minusDays(1))) notifyLocal(context, id(), Period.DAY, now.toLocalDate().toString(), name());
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

    @Override public void onReceive(Context context, Intent intent) {
        if (!ALARM.equals(intent.getAction())) { reschedule(context); return; }
        if (intent.hasExtra("once")) {
            Once.valueOf(intent.getStringExtra("once")).receive(context, intent);
            return;
        }
        Period period = Period.valueOf(intent.getStringExtra("period"));
        if (!enabled(context, period)) return;
        schedule(context, period);
        notifyLocal(context, BASE_ID + period.ordinal(), period, intent.getStringExtra("date"), null);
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
