package au.equinoxsolstice.enchiridion.dev;

import android.content.ContextWrapper;
import android.content.SharedPreferences;
import com.android.layoutlib.bridge.android.BridgeSharedPreferences;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.JournalData.Period;

// Local test using Android Studio's layoutlib. A failed commit changes Android's
// in-process preference map even when the durable snapshot is unchanged.
public final class JournalSaveChecks {
    private static int checks;
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private static final class Storage extends BridgeSharedPreferences {
        final Map<String,String> memory = new HashMap<>(), disk = new HashMap<>();
        int writesLeft;

        @Override public String getString(String key, String fallback) { return memory.getOrDefault(key, fallback); }
        @Override public boolean contains(String key) { return memory.containsKey(key); }
        @Override public Editor edit() {
            Map<String,String> changes = new HashMap<>();
            return (Editor) Proxy.newProxyInstance(Editor.class.getClassLoader(), new Class<?>[]{Editor.class},
                (editor, method, args) -> {
                    switch (method.getName()) {
                        case "remove": changes.put((String) args[0], null); return editor;
                        case "putString": changes.put((String) args[0], (String) args[1]); return editor;
                        case "commit":
                            changes.forEach((k,v) -> { if (v == null) memory.remove(k); else memory.put(k,v); });
                            if (writesLeft == 0) return false;
                            writesLeft--;
                            disk.clear();
                            disk.putAll(memory);
                            return true;
                        default: throw new AssertionError(method.getName());
                    }
                });
        }

        JournalData open(boolean restart) {
            if (restart) { memory.clear(); memory.putAll(disk); }
            return new JournalData(new ContextWrapper(null) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) { return Storage.this; }
            });
        }
    }

    private static void interrupted(Period period, int writes, boolean existing) throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 31);
        String key = period.key(day), neighbour = period.key(period.shift(day, 1));
        String original = "{\"body\":\"Earlier\"}", other = "{\"body\":\"Neighbour\"}";
        Storage storage = new Storage();
        if (existing) storage.disk.put(key, original);
        storage.disk.put(neighbour, other);
        storage.writesLeft = writes;
        JournalData data = storage.open(true);
        JSONObject latest = new JSONObject().put("body", "Latest draft");
        check(!data.save(period, day, latest), "report failed save");
        check(existing ? original.equals(storage.disk.get(key)) : !storage.disk.containsKey(key), "prior entry intact");
        check(other.equals(storage.disk.get(neighbour)), "neighbour intact");

        JournalData reopened = storage.open(false);
        check(reopened.hasDraft(period, day), "recreated activity must still see the pending draft");
        check(existing ? original.equals(storage.memory.get(key)) : !storage.memory.containsKey(key), "no false save in memory");
        check("Latest draft".equals(reopened.read(period, day).getString("body")), "recover latest text");
        if (writes == 1) {
            reopened = storage.open(true);
            check(reopened.hasDraft(period, day), "retained draft after restart");
            check("Latest draft".equals(reopened.read(period, day).getString("body")), "prefer retained draft");
        } else {
            check(!storage.disk.containsKey("draft/" + key), "no durable draft when all writes fail");
        }
        storage.writesLeft = 2;
        check(reopened.save(period, day, reopened.read(period, day)), "retry succeeded");
        JournalData after = storage.open(true);
        check(!after.hasDraft(period, day), "retry cleared draft");
        check("Latest draft".equals(after.read(period, day).getString("body")), "latest text reopened");
        check(other.equals(storage.disk.get(neighbour)), "neighbour unchanged after retry");
    }

    private static void unreadable(Period period, boolean draft) throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 31);
        String key = period.key(day);
        Storage storage = new Storage();
        String good = new JSONObject().put("body", "Synthetic original").toString();
        if (draft) storage.disk.put(key, good);
        storage.disk.put(draft ? "draft/" + key : key, "{damaged synthetic data");
        Map<String, String> before = new HashMap<>(storage.disk);
        for (int launch = 0; launch < 2; launch++) {
            JournalData data = storage.open(true);
            try {
                data.read(period, day);
                throw new AssertionError("a damaged record must not become editable");
            } catch (JournalData.UnreadableEntry expected) {
                check(expected.getMessage().contains(period.title(day)) && !expected.getMessage().contains("synthetic"),
                    "report only the affected period");
            }
            if (period == Period.DAY) check(data.hasDailyEntry(day), "unreadable day keeps its calendar marker");
            check(storage.memory.equals(before) && storage.disk.equals(before), "all copies survive reopening");
        }
    }

    public static void main(String[] args) throws Exception {
        for (Period period : Period.values()) {
            unreadable(period, false);
            unreadable(period, true);
            for (int writes : new int[]{1, 0}) {
                interrupted(period, writes, true);
                interrupted(period, writes, false);
            }
        }
        System.out.println("PASS " + checks + " Android journal save checks");
    }
}
