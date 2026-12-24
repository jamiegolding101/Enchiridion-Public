package au.equinoxsolstice.enchiridion.dev;

import java.util.function.BiConsumer;

// The commercial preview supports patient-controlled review without any demo endpoints.
final class PracticeTrials {
    static void menu(String app, BiConsumer<String,Class<?>> add) { }
    static String guidance() {
        return "Show an edited report on your phone or explicitly choose a password-protected PDF. Confirm the person and device before sending. Share the password separately.";
    }
}
