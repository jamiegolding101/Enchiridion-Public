package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;

/** Standalone synthetic tests; no Android, account or network needed. */
public final class DiscoveryChecks {
    static int checks;
    static void check(boolean pass, String what) {
        if (!pass) throw new AssertionError(what);
        checks++;
    }
    public static void main(String[] args) throws Exception {
        LocalDate start = LocalDate.of(2024, 2, 26), end = start.plusDays(7);
        NavigableMap<LocalDate,Double> minutes = new TreeMap<>(), ratings = new TreeMap<>();
        for (int i=0; i<6; i++) {
            minutes.put(start.plusDays(i), i<3 ? 0d : 35d);
            ratings.put(start.plusDays(i+1), new double[]{3,4,9,6,7,8}[i]);
        }
        minutes.put(end, 80d); ratings.put(end.plusDays(1), 10d);
        minutes.put(start.minusDays(1), 1d); ratings.put(start, 1d);
        Discovery next = new Discovery(Discovery.Kind.MOVEMENT, start, end, minutes, ratings);
        check(next.pairs.size()==6, "six next-day pairs, neither boundary leaks");
        check(next.possible==7 && next.direction==1, "one gap and higher following energy");
        check(next.lowMedian==4 && next.highMedian==7, "use medians not averages");
        check(next.exception && next.lowExample.rating==9 && next.highExample.rating==6, "strongest exception");
        check(next.low.size()==3 && next.low.get(0).amount==0, "explicit zero included");
        ratings.remove(start.plusDays(2));
        Discovery sparse = new Discovery(Discovery.Kind.MOVEMENT, start, end, minutes, ratings);
        check(sparse.pairs.size()==5 && sparse.direction==0, "missing calendar day never paired to next available log");
        NavigableMap<LocalDate,Double> sleep = new TreeMap<>(), mood = new TreeMap<>(), social = new TreeMap<>();
        for (int i=0;i<1500;i++) {
            LocalDate date=start.plusDays(i);
            sleep.put(date, i%2==0 ? 6d : 8d);
            social.put(date, i%2==0 ? 0d : 1d);
            mood.put(date, i%2==0 ? 2d : 4d);
        }
        Discovery longRun = new Discovery(Discovery.Kind.SLEEP,start,start.plusDays(1499),sleep,mood);
        check(longRun.direction==1 && longRun.low.size()==750 && longRun.high.size()==750, "multi-year same-day evidence");
        Discovery lag = new Discovery(Discovery.Kind.CONTACT,start,end,social,mood);
        check(lag.direction==-1 && lag.pairs.size()==7 && !lag.exception, "explicit no contact vs yes, next day only");
        check(new Discovery(Discovery.Kind.SLEEP,start,start.plusDays(4),sleep,mood).direction==0, "do not expand sparse window");
        sleep.replaceAll((date,hours) -> 7d);
        check(!new Discovery(Discovery.Kind.SLEEP,start,end,sleep,mood).enough, "never split ties");
        sleep.replaceAll((date,hours) -> social.get(date)==0 ? 7d : 7.25);
        check(!new Discovery(Discovery.Kind.SLEEP,start,end,sleep,mood).separated, "small duration differences suppressed");
        mood.replaceAll((date,rating) -> 3d);
        check(new Discovery(Discovery.Kind.CONTACT,start,end,social,mood).direction==0, "flat is not a discovery");
        String prompt = next.interpretation();
        check(prompt.contains("Exercise") && prompt.contains("Energy") && prompt.contains("6 of 7") && prompt.contains("overlap"), "scope and exception");
        check(!prompt.contains("2024") && !prompt.contains("9.0") && !prompt.contains("Sleep"), "no dates, individual examples or other series");
        boolean refused=false;
        try { sparse.interpretation(); } catch (IllegalStateException expected) { refused=true; }
        check(refused,"no AI request from insufficient evidence");
        // Four matched pairs per group in the first half and three in the second.
        // The overall result favours longer sleep even though the later group reverses.
        sleep.clear();
        mood.clear();
        for (int i = 0; i < 14; i++) {
            LocalDate day = start.plusDays(i);
            boolean longer = i % 2 == 1;
            sleep.put(day, longer ? 8d : 6d);
            mood.put(day, longer == (i < 8) ? 5d : 1d);
        }
        Discovery mixed = new Discovery(Discovery.Kind.SLEEP,start,start.plusDays(15),sleep,mood);
        check(mixed.direction == 1 && mixed.reversesOverTime(), "earlier and later results disagree");
        check(mixed.interpretation().contains(mixed.reversalNote()), "explain reversal without exposing dates");
        check(!longRun.reversesOverTime(), "stable multi-year result");
        mood.remove(start.plusDays(13));
        check(!new Discovery(Discovery.Kind.SLEEP,start,start.plusDays(15),sleep,mood).reversesOverTime(),
            "no reversal claim when a subgroup is too small");
        // Ten calendar years with just six observations. A displayed percentage
        // or AI prompt must not silently shorten the denominator to the logged days.
        LocalDate last = start.plusYears(10).minusDays(1);
        sleep.clear();
        mood.clear();
        for (int i = 0; i < 6; i++) {
            LocalDate day = start.plusYears(i);
            sleep.put(day, i < 3 ? 6d : 8d);
            mood.put(day, i < 3 ? 2d : 4d);
        }
        sleep.put(last, Double.NaN);
        mood.put(last, 4d);
        Discovery decade = new Discovery(Discovery.Kind.SLEEP, start, last, sleep, mood);
        check(decade.pairs.size() == 6 && decade.possible == 3653, "leap years and missing data");
        check(decade.interpretation().contains("6 of 3653 possible pairs"), "coverage in AI preview");
        check(!decade.reversesOverTime(), "no inferred reversal in empty years");
        check(decade.interpretation().contains("3647 possible pairs are missing"), "sparse evidence is explicit");
        check(next.coverageNote().startsWith("1 possible pair is missing"), "single missing pair");
        check(longRun.coverageNote().isEmpty(), "complete coverage");
        // Malformed imported readings must never create a comparison or an AI prompt.
        sleep.put(start, -2d);
        mood.put(start.plusYears(1), 6d);
        Discovery damaged = new Discovery(Discovery.Kind.SLEEP, start, last, sleep, mood);
        check(damaged.pairs.size() == 4 && damaged.direction == 0, "invalid sleep and mood are missing");
        check(damaged.coverageNote().startsWith("3649 "), "bad data stays in the coverage denominator");
        // Give every next day a valid mood, isolating the two missing contacts.
        for (int day = 1; day <= 7; day++) mood.put(start.plusDays(day), 3.5d);
        social.put(start, 2d);
        social.put(start.plusDays(1), null);
        check(new Discovery(Discovery.Kind.CONTACT, start, end, social, mood).pairs.size() == 5,
            "only explicit zero and one are contact readings");
        // A pooled tie can hide a complete reversal. The 13th date supplies
        // energy for the last exercise day, never a new exercise pair.
        minutes.clear();
        ratings.clear();
        for (int i = 0; i < 12; i++) {
            boolean active = i % 2 == 1;
            minutes.put(start.plusDays(i), active ? 30d : 0d);
            ratings.put(start.plusDays(i + 1), active == (i < 6) ? 8d : 3d);
        }
        Discovery tie = new Discovery(Discovery.Kind.MOVEMENT, start, start.plusDays(12), minutes, ratings);
        check(tie.direction == 0 && tie.reversesOverTime(), "opposite halves despite equal overall medians");
        check(tie.reversal.earlier.lowRating == 3 && tie.reversal.earlier.highRating == 8, "earlier energy");
        check(tie.reversal.later.lowRating == 8 && tie.reversal.later.highRating == 3, "later energy");
        check(tie.reversal.later.highCount == 3 && tie.reversal.earlier.lowCount == 3, "lagged counts");
        check(mixed.reversal.earlier.highCount == 4 && mixed.reversal.later.highCount == 3, "unequal halves");
        check(!mixed.interpretation().contains(start.toString()), "local dates stay out of the request");
        ratings.remove(start.plusDays(12));
        check(!new Discovery(Discovery.Kind.MOVEMENT, start, start.plusDays(12), minutes, ratings)
            .reversesOverTime(), "incomplete later group");
        System.out.println("PASS " + checks + " discovery checks");
    }
}
