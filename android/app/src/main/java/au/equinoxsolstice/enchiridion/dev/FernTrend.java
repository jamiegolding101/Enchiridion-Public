package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.text.NumberFormat;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Eight fixed weeks shared by the fictional journal and its independent portal example. */
final class FernTrend {
    static final LocalDate FIRST = LocalDate.of(2026,10,29);
    static final LocalDate LAST = FIRST.plusDays(55);
    static final String TITLE = "Fictional · Riley’s eight-week review";
    static final String QUESTION = "My walks are getting longer. Why do some mornings still feel tiring?";
    static final List<String> TRACKERS = Arrays.asList("Sleep","Exercise","Mood","Energy");

    private static void log(JSONObject day, String key, double value, String time) {
        JSONObject reading = new JSONObject();
        JournalData.put(reading,"value",Double.toString(value));
        JournalData.put(reading,"time",time);
        JournalData.put(day,key,new JSONArray().put(reading));
    }

    static JSONObject entry(LocalDate date) {
        int i = (int)ChronoUnit.DAYS.between(FIRST,date);
        if (i < 0 || i >= 56) throw new IllegalArgumentException("Outside sample");
        int fortnight = i / 14;
        int day = i % 7;
        double[] sleep = {0,-0.5,0.5,0,1,-1,0};
        int minutes = 10 + 10 * fortnight;
        int[] walks = {0,minutes+5,minutes+10,minutes,2*minutes-15,0,minutes};
        int[] mood = {0,-1,1,0,0,1,-1};
        int[] energy = {0,-1,1,0,-2,1,1};
        String[] notes = {
            "I took a rest day and read on the veranda.",
            "I took the short path before breakfast.",
            "A friend joined me by the river. The walk felt easier.",
            "I went out before the afternoon rain.",
            "I slept longer but felt tired this morning.",
            "I forgot to log my walk. I had energy for the garden.",
            "I missed the sleep log and got outside after lunch."
        };
        JSONObject result = new JSONObject();
        JournalData.put(result,"body","Fictional journal · Riley · Week " + (1+i/7) + "\n" + notes[day]);
        // One unlogged night and walk each week. Thursday is an explicit zero.
        if (day != 6) log(result,"Sleep",6 + 0.5*fortnight + sleep[day],"07:00");
        if (day != 5) log(result,"Exercise",walks[day],"15:00");
        log(result,"Mood",new int[]{2,3,3,4}[fortnight] + mood[day],"18:00");
        log(result,"Energy",4 + fortnight + energy[day],"08:00");
        return result;
    }

    static String report(java.util.function.Function<LocalDate, JSONObject> source) {
        PractitionerReport.DayReader reader = date -> {
            JSONObject day = source.apply(date);
            Map<String,Double> values = new LinkedHashMap<>();
            for (String key : TRACKERS) values.put(key,JournalData.value(day,key,""));
            return values;
        };
        PractitionerReport.Window recent = new PractitionerReport.Window(FIRST.plusDays(28),LAST,TRACKERS,reader);
        PractitionerReport.Window earlier = PractitionerReport.preceding(recent,TRACKERS,reader);
        Map<String,String> labels = new LinkedHashMap<>();
        for (String key : TRACKERS) labels.put(key,key);
        NumberFormat number = NumberFormat.getNumberInstance(Locale.ENGLISH);
        return PractitionerReport.report(recent,earlier,labels,(key,amount) -> {
            String unit = key.equals("Sleep") ? "hours" : key.equals("Exercise") ? "min" :
                key.equals("Mood") ? "/ 5" : "/ 10";
            return number.format(amount) + " " + unit;
        });
    }
}
