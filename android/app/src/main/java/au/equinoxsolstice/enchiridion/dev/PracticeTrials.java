package au.equinoxsolstice.enchiridion.dev;

import java.util.function.BiConsumer;

// Only registered practice trials receive a menu item. No journal data crosses this boundary.
final class PracticeTrials {
    static void menu(String app, BiConsumer<String,Class<?>> add) {
        if (app.equals("au.equinoxsolstice.enchiridion")
                || app.equals("au.equinoxsolstice.enchiridion.owner036")
                || app.equals("au.equinoxsolstice.enchiridion.backend.journalqa"))
            add.accept("Fern Practice", FernWifiActivity.class);
        add.accept("Sharing demo", SharingDemoActivity.class);
    }

    static String guidance() {
        return "Sharing demos use fictional records. Fern Practice can send sample information to a paired computer. Never enter real patient details in a demo.";
    }
}
