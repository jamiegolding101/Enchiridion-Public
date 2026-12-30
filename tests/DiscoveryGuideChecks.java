package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.TreeMap;

public final class DiscoveryGuideChecks {
    private static void check(boolean passed, String example) {
        if (!passed) throw new AssertionError(example);
    }

    public static void main(String[] args) {
        LocalDate start = LocalDate.of(2026, 12, 20);
        LocalDate end = start.plusDays(7);
        TreeMap<LocalDate,Double> minutes = new TreeMap<>(), energy = new TreeMap<>();
        Discovery.Kind movement = Discovery.Kind.MOVEMENT;
        String empty = DiscoveryGuide.summary(new Discovery(movement, start, start, minutes, energy));
        check(empty.contains("longer period") && empty.contains("following day"), "single day");
        check(DiscoveryGuide.summary(new Discovery(Discovery.Kind.SLEEP, start, end, minutes, energy))
            .contains("same day"), "sleep pairing");
        double[] ratings = {3, 4, 9, 6, 7, 8};
        for (int i = 0; i < ratings.length; i++) {
            minutes.put(start.plusDays(i), i < 3 ? 0d : 35d);
            energy.put(start.plusDays(i + 1), ratings[i]);
        }
        Discovery sample = new Discovery(movement, start, end, minutes, energy);
        String summary = DiscoveryGuide.summary(sample);
        check(summary.contains("4/10") && summary.contains("7/10") && summary.contains("overlap"), "exception");
        energy.remove(start.plusDays(3));
        String incomplete = DiscoveryGuide.summary(new Discovery(movement, start, end, minutes, energy));
        check(incomplete.contains("1 more pair") && !incomplete.contains("/10"), "missing is unknown");
        energy.put(start.plusDays(3), 9d);
        energy.replaceAll((day, value) -> 4d);
        check(DiscoveryGuide.summary(new Discovery(movement, start, end, minutes, energy))
            .contains("No clear difference"), "flat ratings");
        minutes.replaceAll((day, value) -> value == 0 ? 0d : 10d);
        check(DiscoveryGuide.summary(new Discovery(movement, start, end, minutes, energy))
            .contains("less than 15"), "small difference");
        minutes.replaceAll((day, value) -> 0d);
        check(DiscoveryGuide.summary(new Discovery(movement, start, end, minutes, energy))
            .contains("two groups"), "identical logs");
        check(DiscoveryGuide.summary(new Discovery(Discovery.Kind.CONTACT, start, end, minutes, energy))
            .contains("three no"), "one-sided contact answers");
        // The later half contradicts the earlier one even when the pooled
        // median points in a single direction.
        minutes.clear();
        energy.clear();
        for (int i = 0; i < 14; i++) {
            boolean more = i % 2 == 1;
            minutes.put(start.plusDays(i), more ? 45d : 5d);
            energy.put(start.plusDays(i + 1), more == (i < 8) ? 2d : 8d);
        }
        Discovery changing = new Discovery(movement, start, start.plusDays(16), minutes, energy);
        check(changing.direction < 0 && changing.headline().contains("Mixed results"), "no one-sided headline");
        check(DiscoveryGuide.summary(changing).contains("lower in the first half and higher in the second"), "order");
        check(DiscoveryGuide.halfEvidence(changing, true).contains("More exercise · 2/10 (4 days)"), "earlier median");
        check(DiscoveryGuide.halfEvidence(changing, false).contains("More exercise · 8/10 (3 days)"), "later median");
        Discovery tied = new Discovery(movement, start.plusDays(2), start.plusDays(14), minutes, energy);
        check(tied.direction == 0 && DiscoveryGuide.hasFinding(tied), "show a reversal despite a pooled tie");
        check(sample.headline().startsWith("Higher median energy"), "ordinary comparison unchanged");
        System.out.println("14 local guidance scenarios passed");
    }
}
