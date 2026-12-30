package au.equinoxsolstice.enchiridion.dev;

public final class JournalDictationChecks {
    private static int checks;

    private static void check(String initial, boolean focused, int start, int end, String words, String expected) {
        JournalDictation request = new JournalDictation(initial, focused, start, end);
        StringBuilder field = new StringBuilder(initial);
        field.insert(request.position, request.insertion(field, words));
        if (!expected.contentEquals(field)) throw new AssertionError("Unexpected insertion in case " + checks);
        checks++;
    }

    public static void main(String[] args) {
        check("", false, 0, 0, "  Hello  ", "Hello");
        check("Today", false, 0, 0, "I walked.", "Today I walked.");
        check("Today.", true, 5, 5, "I walked", "Today I walked.");
        check("a walk", true, 2, 2, "long", "a long walk");
        check("My day", true, 6, 3, "was quiet", "My day was quiet");
        check("My day", true, 3, 6, "was quiet", "My day was quiet");
        check("Start\n", true, 6, 6, "A new line", "Start\nA new line");
        check("Here", true, 0, 0, "Begin", "Begin Here");
        check("Kept", true, 1, 3, null, "Kept");
        check("Kept", true, 1, 3, "   ", "Kept");
        check("🌿", true, 1, 1, "Garden", "🌿 Garden");
        check("Done", true, -1, -1, ".", "Done.");
        check("(first)", true, 1, 1, "very", "(very first)");
        JournalDictation pending = new JournalDictation("Original", true, 2, 2);
        if (!pending.insertion("Changed", "late result").isEmpty()) throw new AssertionError("Stale result");
        System.out.println("Passed " + (checks + 1) + " journal dictation checks");
    }
}
