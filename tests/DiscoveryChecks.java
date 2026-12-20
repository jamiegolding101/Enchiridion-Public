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
        System.out.println("PASS " + checks + " discovery checks");
    }
}
