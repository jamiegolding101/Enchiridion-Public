package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;

public final class YearHistoryChecks {
    private static int assertions;
    static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
        assertions++;
    }
    public static void main(String[] args) {
        TreeMap<LocalDate,Double> exercise=new TreeMap<>(), energy=new TreeMap<>();
        TreeSet<LocalDate> days=new TreeSet<>(),events=new TreeSet<>(),writing=new TreeSet<>();
        for (int y : new int[]{2019,2021,2023,2024}) {
            LocalDate first=LocalDate.of(y,2,26);
            for (int n=0;n<6;n++) {
                LocalDate day=first.plusDays(n);
                days.add(day); days.add(day.plusDays(1));
                exercise.put(day,n<3 ? 0d : 30d);
                double rating=new double[]{3,4,9,6,7,8}[n];
                energy.put(day.plusDays(1), y==2021 ? 11-rating : rating);
            }
            writing.add(first); events.add(first.plusDays(2));
        }
        LocalDate boundary=LocalDate.of(2023,12,31);
        exercise.put(boundary,0d); energy.put(boundary.plusDays(1),10d);
        days.add(boundary); days.add(boundary.plusDays(1));
        LocalDate end=LocalDate.of(2024,3,10);
        exercise.put(end.plusDays(1),999d); days.add(end.plusDays(1)); writing.add(end.plusDays(1));
        days.add(LocalDate.of(2022,3,1));
        Map<String,NavigableMap<LocalDate,Double>> series=new HashMap<>();
        series.put("Exercise",exercise);series.put("Energy",energy);
        YearHistory h=new YearHistory("Exercise",days,end,series,events,writing);
        check(h.years.size()==5,"whole gap year excluded from recorded years");
        YearHistory.Year latest=h.years.get(0), empty=h.years.get(2);
        check(latest.span.days==70 && latest.span.logged==6 && latest.zeros==3 && latest.span.average==15,"leap year and real zeroes");
        check(latest.coverage().equals("6/70 days logged · 64 missing · 3 zeroes"),"missing days");
        check(latest.events.size()==1 && latest.writing.size()==1,"private dates bounded");
        check(latest.months(exercise).size()==3 && latest.months(exercise).get(1).days==29 && latest.months(exercise).get(2).days==10,"calendar months");
        check(latest.months(exercise).get(0).logged==0 && Double.isNaN(latest.months(exercise).get(0).average),"gap month");
        check(empty.span.logged==0 && Double.isNaN(empty.span.average) && empty.zeros==0,"no fabricated baseline");
        check(h.years.get(4).span.start.equals(days.first()),"partial oldest year");
        Discovery d=latest.comparisons.get(Discovery.Kind.MOVEMENT);
        check(d.direction==1 && d.pairs.size()==6 && d.lowMedian==4 && d.highMedian==7,"matched medians");
        check(d.exception && d.lowExample.rating==9 && d.highExample.rating==6,"strongest counterexample");
        check(h.years.get(1).comparisons.get(Discovery.Kind.MOVEMENT).pairs.size()==6,"no cross-year outcomes");
        check(h.recurrence(Discovery.Kind.MOVEMENT).equals("Exercise & next-day energy · 3 higher · 1 lower · 0 no clear difference · 1 insufficient"),"repeated direction and reversal");
        check(h.recurrence(Discovery.Kind.SLEEP).isEmpty(),"disabled inputs");
        check(new YearHistory("",days,end,Collections.emptyMap(),events,writing).years.get(0).writing.size()==1,"writing only");
        System.out.println("Passed "+assertions+" year history checks");
    }
}
