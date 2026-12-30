package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import java.io.FileOutputStream;

/** Public fictional fixture. Only the encrypted file is available for independent inspection. */
final class PdfChecks {
    static void checkAttachment(Context context, android.net.Uri uri, String reviewed) {
        android.content.ContentResolver resolver = context.getContentResolver();
        try {
            byte[] pdf = JournalBackup.read(resolver.openInputStream(uri));
            try (PDDocument ignored = PDDocument.load(pdf)) {
                throw new AssertionError("PDF requires a password");
            } catch (InvalidPasswordException expected) { /* Correct. */ }
            try (PDDocument opened = PDDocument.load(pdf, "Fictional PDF check")) {
                checkProperties(opened);
                if (opened.getNumberOfPages() != 1) throw new AssertionError("edited report");

                // Compare the whole fictional page, including the fixed header and footer.
                // Extra text such as a private name or an earlier edit must also fail the check.
                com.tom_roush.pdfbox.text.PDFTextStripper reader = new com.tom_roush.pdfbox.text.PDFTextStripper();
                reader.setSortByPosition(true);
                String page = reader.getText(opened).replaceAll("\\s+", " ").trim();
                String expected = "Enchiridion PERSONAL REPORT " + reviewed
                    + " Private / Prepared for discussion Page 1";
                if (!expected.equals(page)) throw new AssertionError("unexpected text in reviewed PDF");
            }
            try (android.os.ParcelFileDescriptor ignored = resolver.openFileDescriptor(uri, "w")) {
                throw new AssertionError("attachment must be read only");
            } catch (java.io.FileNotFoundException expected) { /* Correct. */ }
        } catch (java.io.IOException error) { throw new AssertionError(error); }
    }

    static void checkStopped(Context context, android.net.Uri uri) {
        android.content.ContentResolver resolver = context.getContentResolver();
        if (PatientPdf.remainingMillis()!=0 || resolver.getType(uri)!=null)
            throw new AssertionError("stopped report still visible");
        try {
            try (java.io.InputStream ignored = resolver.openInputStream(uri)) {
                throw new AssertionError("discarded attachment reopened");
            } catch (java.io.FileNotFoundException expected) { /* Correct. */ }
        } catch (java.io.IOException error) { throw new AssertionError(error); }
    }

    private static void checkProperties(PDDocument document) {
        if (!document.getDocumentInformation().getMetadataKeys().isEmpty()
                || document.getDocumentCatalog().getCOSObject().containsKey(COSName.METADATA))
            throw new AssertionError("document properties included");
        for (PDPage page : document.getPages()) {
            if (page.getCOSObject().containsKey(COSName.METADATA))
                throw new AssertionError("page properties included");
        }
    }

    static void checkReportProperties(Context context) throws Exception {
        // Inspect a real encrypted export, then add fictional properties in memory
        // so this also checks removal on devices whose PDF writer adds none.
        String password = "Fictional PDF check";
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 85; i++) body.append("A short fictional walk.\n");
        byte[] pdf = ReportPdf.create(context, body.toString(), password);
        try (PDDocument report = PDDocument.load(pdf, password)) {
            if (report.getNumberOfPages() < 2) throw new AssertionError("expected several pages");
            checkProperties(report);
            report.getDocumentInformation().setAuthor("Fictional author");
            report.getDocumentInformation().setTitle("Unshared title");
            report.getDocumentInformation().setCreationDate(java.util.Calendar.getInstance());
            report.getDocumentCatalog().setMetadata(new com.tom_roush.pdfbox.pdmodel.common.PDMetadata(report));
            report.getPage(1).setMetadata(new com.tom_roush.pdfbox.pdmodel.common.PDMetadata(report));
            ReportPdf.removeReportProperties(report);
            checkProperties(report);
        }
    }

    static void run(Context context) throws Exception {
        String password = "Fictional PDF check";
        if (ReportPdf.validPassword("short") || ReportPdf.validPassword("              "))
            throw new AssertionError("invalid password accepted");
        StringBuilder text = new StringBuilder("Appointment notes   /   Fictional example\n\n");
        for (int day = 1; day <= 52; day++) {
            text.append("Day ").append(day).append("   •   A walk near the café helped me unwind.\n");
        }
        text.append("\nNext visit   /   Discuss my sleep routine.");
        byte[] pdf = ReportPdf.create(context, text.toString(), password);
        try (PDDocument wrong = PDDocument.load(pdf, "wrong password")) {
            throw new AssertionError("accepted wrong password");
        } catch (InvalidPasswordException expected) { /* Expected refusal. */ }
        try (PDDocument correct = PDDocument.load(pdf, password)) {
            checkProperties(correct);
            if (correct.getNumberOfPages() != 2) throw new AssertionError("pagination");
        }
        try (FileOutputStream output = context.openFileOutput("fixture.pdf", Context.MODE_PRIVATE)) {
            output.write(pdf);
        }
        checkLongReport(context, password);
    }

    // Exercise the editor limit and a long word that must wrap without spaces.
    private static void checkLongReport(Context context, String password) throws Exception {
        StringBuilder report = new StringBuilder();
        for (int i = 0; i < 400; i++) report.append('W');
        while (report.length() < ReportDraft.MAX_TEXT) report.append(" Fictional walk beside the river.");
        String ending = " End of maximum length example.";
        report.setLength(ReportDraft.MAX_TEXT - ending.length());
        report.append(ending);
        byte[] bytes = ReportPdf.create(context, report.toString(), password);
        try (PDDocument document = PDDocument.load(bytes, password)) {
            checkProperties(document);
            if (document.getNumberOfPages() < 5) throw new AssertionError("long report truncated");
        }
        try (FileOutputStream out = context.openFileOutput("long.pdf", Context.MODE_PRIVATE)) {
            out.write(bytes);
        }
        try {
            ReportPdf.create(context, report + "!", password);
            throw new AssertionError("oversized report accepted");
        } catch (IllegalArgumentException expected) { /* One character over the limit. */ }
    }
}
