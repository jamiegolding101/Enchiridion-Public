package au.equinoxsolstice.enchiridion.dev;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Describe the existing local comparison. Never add a measurement or change the AI request. */
final class DiscoveryGuide {
    private DiscoveryGuide() {}

    // A pooled tie can hide two opposing comparisons. Keep the local card
    // discoverable without enabling an AI request for a tie.
    static boolean hasFinding(Discovery check) {
        return check.direction != 0 || check.reversesOverTime();
    }

    private static String changeSummary(Discovery check) {
        String subject;
        switch (check.kind) {
            case MOVEMENT: subject = "Median next-day energy after more exercise"; break;
            case CONTACT: subject = "Median next-day mood after social contact"; break;
            default: subject = "Median mood on longer sleep days";
        }
        return subject + (check.reversal.earlier.direction > 0
            ? " was higher in the first half and lower in the second."
            : " was lower in the first half and higher in the second.");
    }

    static String halfEvidence(Discovery check, boolean first) {
        Discovery.Half half = first ? check.reversal.earlier : check.reversal.later;
        String scale = check.kind == Discovery.Kind.MOVEMENT ? "/10" : "/5";
        return (first ? "First half" : "Second half")
            + "\n" + check.groupName(false) + " · " + number(half.lowRating) + scale + " (" + half.lowCount + " days)"
            + "\n" + check.groupName(true) + " · " + number(half.highRating) + scale + " (" + half.highCount + " days)";
    }

    static String summary(Discovery check) {
        if (check.reversesOverTime()) return changeSummary(check);
        int count = check.pairs.size();
        if (count < 6) {
            int missing = 6 - count;
            String scope = check.possible < 6 ? "Choose a longer period. " : "";
            String minimum = missing == 1 ? "At least 1 more pair" : "At least " + missing + " more pairs";
            return scope + minimum + " needed, with three in each group. " + pairing(check.kind);
        }
        if (!check.enough) {
            if (check.kind == Discovery.Kind.CONTACT) {
                return "A comparison needs three yes and three no answers, each with next-day mood.";
            }
            return "Too many similar durations to form two groups of at least three. Try a wider date range.";
        }
        if (!check.separated) {
            return check.kind == Discovery.Kind.SLEEP
                ? "The groups differ by less than 30 minutes of median sleep."
                : "The groups differ by less than 15 minutes of median exercise.";
        }

        String scale = check.kind == Discovery.Kind.MOVEMENT ? "10" : "5";
        String medians = check.groupName(false) + " · " + number(check.lowMedian) + "/" + scale
            + "\n" + check.groupName(true) + " · " + number(check.highMedian) + "/" + scale;
        if (check.direction == 0) return "No clear difference in median ratings.\n" + medians;
        return medians + (check.exception ? "\nSome ratings overlap. Open to see the dates." : "");
    }

    private static String pairing(Discovery.Kind kind) {
        if (kind == Discovery.Kind.SLEEP) return "Pair sleep and mood on the same day.";
        if (kind == Discovery.Kind.MOVEMENT) return "Pair exercise with energy the following day.";
        return "Pair social contact with mood the following day.";
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
