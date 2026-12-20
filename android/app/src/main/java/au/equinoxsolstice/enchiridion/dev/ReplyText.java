package au.equinoxsolstice.enchiridion.dev;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Native, non-interactive styling for model output. The stored response is untouched. */
final class ReplyText {
    private static final Pattern HEADING = Pattern.compile("^ {0,3}#{1,6}\\s+(.+)$");
    private static final Pattern ITEM = Pattern.compile("^(\\s*)[-+*]\\s+");
    private static final Pattern INLINE = Pattern.compile(
        "(`)([^`]+)`|([*]{2}|__)(.+?)\\3|(?<![\\w*])([*_])(?=\\S)(.+?)\\5(?!\\w)");
    private static final int FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    static CharSequence render(String source) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        boolean code = false, first = true;
        for (String line : source.split("\\r?\\n", -1)) {
            if (line.trim().startsWith("```")) { code = !code; continue; }
            if (!first) out.append('\n');
            first = false;
            int start = out.length();
            if (code) {
                out.append(line);
                if (!line.isEmpty()) out.setSpan(new TypefaceSpan("monospace"), start, out.length(), FLAGS);
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            boolean title = heading.matches();
            if (title) line = heading.group(1);
            else line = ITEM.matcher(line).replaceFirst("$1• ");
            Matcher marker = INLINE.matcher(line);
            int last = 0;
            while (marker.find()) {
                out.append(line, last, marker.start());
                int at = out.length();
                if (marker.group(1) != null) {
                    out.append(marker.group(2));
                    out.setSpan(new TypefaceSpan("monospace"), at, out.length(), FLAGS);
                } else {
                    boolean strong = marker.group(3) != null;
                    out.append(marker.group(strong ? 4 : 6));
                    out.setSpan(new StyleSpan(strong ? Typeface.BOLD : Typeface.ITALIC), at, out.length(), FLAGS);
                }
                last = marker.end();
            }
            out.append(line, last, line.length());
            if (title && out.length() > start) {
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), FLAGS);
                out.setSpan(new RelativeSizeSpan(1.10f), start, out.length(), FLAGS);
            }
        }
        return out;
    }
}
