package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;

/** Run with the Android SDK compile jar on the classpath; never opens a connection. */
public final class DiscoveryRequestChecks {
    public static void main(String[] args) throws Exception {
        LocalDate start = LocalDate.of(2022,1,1);
        TreeMap<LocalDate,Double> input = new TreeMap<>(), output = new TreeMap<>();
        for (int i=0; i<8; i++) {
            input.put(start.plusDays(i), i%2==0 ? 6d : 8d);
            output.put(start.plusDays(i), i%2==0 ? 3d : 4d);
        }
        Discovery finding = new Discovery(Discovery.Kind.SLEEP,start,start.plusDays(7),input,output);
        String exact = finding.interpretation();
        JournalRequests selected = new JournalRequests(finding);
        if (!selected.prompt.equals(exact) || selected.count!=1) throw new AssertionError("discovery must not use the whole journal instructions");
        List<String> received = new ArrayList<>();
        selected.run((text,n) -> { received.add(text); return "test-only"; });
        if (!received.equals(Collections.singletonList(exact))) throw new AssertionError("only send what was previewed");
        if (!new JournalRequests("ordinary").prompt.startsWith("Review my Enchiridion journal.")) throw new AssertionError("preserve journal review prompt");
        System.out.println("PASS: one exact aggregate request and unchanged journal prompt");
    }
}
