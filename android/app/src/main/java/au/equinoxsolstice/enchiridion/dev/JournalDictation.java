package au.equinoxsolstice.enchiridion.dev;

/** Work out where to insert dictation without overwriting any of the user's words. */
final class JournalDictation {
    private final String original;
    final int position;

    JournalDictation(String text, boolean focused, int start, int end) {
        original = text;
        int cursor = Math.max(start, end);
        // An unfocused field may still have Android's default cursor at the beginning.
        if (!focused || start < 0 || end < 0 || cursor > text.length()) cursor = text.length();
        if (cursor > 0 && cursor < text.length() && Character.isSurrogatePair(
                text.charAt(cursor - 1), text.charAt(cursor))) cursor++;
        position = cursor;
    }

    // Only the inserted phrase is returned. The editor keeps its existing text and spans.
    String insertion(CharSequence current, String spoken) {
        if (!original.contentEquals(current) || spoken == null) return "";
        String words = spoken.trim();
        if (words.isEmpty()) return "";
        String before = position > 0 && spaceBetween(original.codePointBefore(position), words.codePointAt(0)) ? " " : "";
        String after = position < original.length()
            && spaceBetween(words.codePointBefore(words.length()), original.codePointAt(position)) ? " " : "";
        return before + words + after;
    }

    private static boolean spaceBetween(int left, int right) {
        return !Character.isWhitespace(left) && !Character.isWhitespace(right)
            && "([{“‘".indexOf(left) < 0 && ".,!?;:)]}”’".indexOf(right) < 0;
    }
}
