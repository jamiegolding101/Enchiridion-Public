package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import java.io.FileOutputStream;

/** Public fictional fixture. Only the encrypted file is available for independent inspection. */
final class PdfChecks {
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
            if (correct.getNumberOfPages() != 2) throw new AssertionError("pagination");
        }
        try (FileOutputStream output = context.openFileOutput("fixture.pdf", Context.MODE_PRIVATE)) {
            output.write(pdf);
        }
    }
}
