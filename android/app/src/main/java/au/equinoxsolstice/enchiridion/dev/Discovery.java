package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;

/** A fixed question about two numerical series, never free writing or contact names. */
final class Discovery {
    enum Kind {
        SLEEP("Sleep", "Mood", 0, 0.5, 0.5, "Sleep & mood"),
        MOVEMENT("Exercise", "Energy", 1, 15, 1, "Exercise & next-day energy"),
        CONTACT("Socialising", "Mood", 1, 1, 0.5, "Social contact & next-day mood");
        final String input, outcome, title;
        final int lag;
        final double inputGap, ratingGap;
        Kind(String input, String outcome, int lag, double inputGap, double ratingGap, String title) {
            this.input=input; this.outcome=outcome; this.lag=lag; this.inputGap=inputGap; this.ratingGap=ratingGap; this.title=title;
        }
    }
    static final class Pair {
        final LocalDate day;
        final double amount, rating;
        Pair(LocalDate day, double amount, double rating) {
            this.day=day; this.amount=amount; this.rating=rating;
        }
    }
    final List<Pair> pairs = new ArrayList<>();
    final List<Pair> low, high;
    final double lowMedian, highMedian;
    final Pair lowExample, highExample;
    final boolean exception, enough, separated;
    final int direction;
    final long possible;
    final Reversal reversal;
    final Kind kind;
    final LocalDate start, end;

    Discovery(Kind kind, LocalDate start, LocalDate end, NavigableMap<LocalDate,Double> inputs,
              NavigableMap<LocalDate,Double> outcomes) {
        this.kind=kind; this.start=start; this.end=end;
        possible=end.toEpochDay()-start.toEpochDay()+1-kind.lag;
        for (Map.Entry<LocalDate, Double> item : inputs.subMap(start, true, end, true).entrySet()) {
            LocalDate day = item.getKey();
            if (kind.lag == 1 && day.equals(end)) break;
            Double amount = item.getValue(), rating = outcomes.get(day.plusDays(kind.lag));
            if (usable(kind.input, amount) && usable(kind.outcome, rating))
                pairs.add(new Pair(day, amount, rating));
        }
        List<Pair> sorted = new ArrayList<>(pairs);
        sorted.sort(Comparator.comparingDouble(p -> p.amount));
        int split = 0, size = sorted.size();
        for (int i = 1; i < size; i++) {
            if (sorted.get(i-1).amount < sorted.get(i).amount && Math.abs(size - i*2) < Math.abs(size - split*2)) split = i;
        }
        low = sorted.subList(0, split);
        high = sorted.subList(split, size);
        enough = low.size() >= 3 && high.size() >= 3;
        separated = enough && median(high, false) - median(low, false) >= kind.inputGap;
        lowMedian = median(low, true);
        highMedian = median(high, true);
        double delta = highMedian - lowMedian;
        direction = !separated || Math.abs(delta) < kind.ratingGap ? 0 : delta > 0 ? 1 : -1;
        Comparator<Pair> order = Comparator.comparingDouble(p -> direction * p.rating);
        lowExample = direction == 0 ? null : Collections.max(low, order);
        highExample = direction == 0 ? null : Collections.min(high, order);
        exception = direction != 0 && order.compare(lowExample, highExample) >= 0;
        reversal = findReversal();
    }

    // Imported values may predate validation. Keep zero durations and fractional
    // daily averages, but never count an impossible rating as evidence.
    static boolean usable(String tracker, Double value) {
        if (value == null || !Double.isFinite(value)) return false;
        switch (tracker) {
            case "Mood": return value >= 1 && value <= 5;
            case "Energy": return value >= 1 && value <= 10;
            case "Socialising": return value == 0 || value == 1;
            case "Sleep":
            case "Exercise": return value >= 0;
            default: return true;
        }
    }

    // Keep the same duration groups in both halves. Re-splitting each half by
    // duration would compare different definitions of "longer" and "shorter".
    private Reversal findReversal() {
        if (!separated || pairs.size() < 12) return null;
        // Use eligible input dates. A next-day rating can fall on the final day.
        LocalDate midpoint = start.plusDays(possible / 2);
        Half earlier = compareHalf(midpoint, true);
        if (earlier == null) return null;
        Half later = compareHalf(midpoint, false);
        if (later == null || earlier.direction == later.direction) return null;
        return new Reversal(earlier, later);
    }

    private Half compareHalf(LocalDate midpoint, boolean earlier) {
        List<Pair> smaller = new ArrayList<>(), larger = new ArrayList<>();
        for (Pair pair : low) if (pair.day.isBefore(midpoint) == earlier) smaller.add(pair);
        for (Pair pair : high) if (pair.day.isBefore(midpoint) == earlier) larger.add(pair);
        if (smaller.size() < 3 || larger.size() < 3) return null;
        if (median(larger, false) - median(smaller, false) < kind.inputGap) return null;
        double smallRating = median(smaller, true);
        double largeRating = median(larger, true);
        if (Math.abs(largeRating - smallRating) < kind.ratingGap) return null;
        return new Half(smallRating, largeRating, smaller.size(), larger.size());
    }

    // Keep only the summaries needed to explain a change on the phone.
    static final class Half {
        final double lowRating, highRating;
        final int lowCount, highCount, direction;

        Half(double lowRating, double highRating, int lowCount, int highCount) {
            this.lowRating = lowRating;
            this.highRating = highRating;
            this.lowCount = lowCount;
            this.highCount = highCount;
            direction = highRating > lowRating ? 1 : -1;
        }
    }

    static final class Reversal {
        final Half earlier, later;

        Reversal(Half earlier, Half later) {
            this.earlier = earlier;
            this.later = later;
        }
    }

    boolean reversesOverTime() {
        return reversal != null;
    }

    String reversalNote() {
        return "The median differences point in opposite directions in the first and second halves of this period.";
    }

    private static double median(List<Pair> rows, boolean rating) {
        if (rows.isEmpty()) return Double.NaN;
        double[] sorted = rows.stream().mapToDouble(p -> rating ? p.rating : p.amount).sorted().toArray();
        return (sorted[(sorted.length-1)/2] + sorted[sorted.length/2])/2;
    }

    String groupName(boolean upper) {
        if (kind == Kind.CONTACT) return upper ? "Contact logged: yes" : "Contact logged: no";
        return kind == Kind.SLEEP ? (upper ? "Longer sleep" : "Shorter sleep") : (upper ? "More exercise" : "Less exercise");
    }

    // Show the number of missing pairs, even when the medians look convincing.
    String coverageNote() {
        long missing = possible - pairs.size();
        if (missing <= 0) return "";
        return missing + (missing == 1 ? " possible pair is missing." : " possible pairs are missing.")
            + " Days without both readings are excluded, so the pattern may differ on unlogged days.";
    }

    String headline() {
        if (reversesOverTime()) return kind.title + " · Mixed results";
        if (!enough) return "Not enough matched logs";
        if (!separated) return "Groups too similar";
        if (direction == 0) return "No clear difference";
        String outcome = (direction > 0 ? "Higher" : "Lower") + " median " + kind.outcome.toLowerCase(Locale.ROOT);
        if (kind == Kind.CONTACT) return outcome + " the day after social contact";
        if (kind == Kind.MOVEMENT) return outcome + " the day after more exercise";
        return outcome + " on days with longer sleep logged";
    }

    // Deliberately no journal text, dates, extrema or individual measurements.
    String interpretation() {
        if (direction == 0) throw new IllegalStateException("No clear comparison");
        return "Explain one exploratory comparison in plain English in under 120 words. Use only these aggregate results. "
            + "Do not infer cause, diagnosis, treatment, significance or missing facts. Note limitations, mention exceptions if present, "
            + "and end with one question I can reflect on. Missing logs are unknown.\n\n"
            + aggregateEvidence();
    }

    String aggregateEvidence() {
        if (direction == 0) throw new IllegalStateException("No clear comparison");
        return kind.input + " and " + kind.outcome + (kind.lag == 0 ? " on the same date" : " on the following calendar date")
            + ". Matched " + pairs.size() + " of " + possible + " possible pairs. " + kind.outcome + " scale out of "
            + (kind == Kind.MOVEMENT ? 10 : 5) + ".\n"
            + groupName(false) + ": " + low.size() + " pairs, median " + lowMedian + ".\n"
            + groupName(true) + ": " + high.size() + " pairs, median " + highMedian + ".\n"
            + (coverageNote().isEmpty() ? "" : coverageNote() + " ")
            + (reversesOverTime() ? reversalNote() + " " : "")
            + (exception ? "The rating ranges overlap or touch. Not every pair fits the pattern."
                : "The logged rating ranges do not overlap in this sample.");
    }
}
