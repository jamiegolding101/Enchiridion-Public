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
    final Kind kind;
    final LocalDate start, end;

    Discovery(Kind kind, LocalDate start, LocalDate end, NavigableMap<LocalDate,Double> inputs,
              NavigableMap<LocalDate,Double> outcomes) {
        this.kind=kind; this.start=start; this.end=end;
        possible=end.toEpochDay()-start.toEpochDay()+1-kind.lag;
        for (Map.Entry<LocalDate, Double> item : inputs.subMap(start, true, end, true).entrySet()) {
            LocalDate day = item.getKey(), target = day.plusDays(kind.lag);
            if (target.isAfter(end)) break;
            Double rating = outcomes.get(target);
            if (rating != null && Double.isFinite(rating) && Double.isFinite(item.getValue()))
                pairs.add(new Pair(day, item.getValue(), rating));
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

    String headline() {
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
            + (exception ? "The rating ranges overlap or touch. Not every pair fits the pattern."
                : "The logged rating ranges do not overlap in this sample.");
    }
}
