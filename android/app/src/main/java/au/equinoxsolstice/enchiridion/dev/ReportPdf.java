package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.StaticLayout;
import android.text.TextPaint;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.encryption.*;
import java.io.*;
import java.security.SecureRandom;
import java.util.Base64;

/** Build a portable report using only the edited copy, without opening journal storage. */
final class ReportPdf {
    private ReportPdf() {}

    // Use printable ASCII so a password is entered identically across PDF readers.
    static boolean validPassword(String password) {
        return passwordProblem(password) == null;
    }

    // Keep the existing reader compatibility rules. Never echo the password in feedback.
    static String passwordProblem(String password) {
        if (password.isEmpty()) return "Enter a password for this PDF.";
        if (password.length() > 100) return "Use no more than 100 characters.";
        if (!password.matches("[ -~]+")) return "Use English letters, numbers, spaces or standard keyboard symbols.";
        if (password.trim().length() < 12) return "Use at least 12 characters. Spaces at the ends do not count.";
        return null;
    }

    static byte[] create(Context context, String report, String password) throws IOException {
        if (!SummaryShare.valid(report) || !validPassword(password)) throw new IllegalArgumentException();
        PDFBoxResourceLoader.init(context.getApplicationContext());
        byte[] plain = pages(report);
        try (PDDocument document = PDDocument.load(plain)) {
            removeReportProperties(document);
            document.getDocument().setVersion(1.7f);
            // PDF has separate owner and reader passwords. Generate a fresh owner
            // password so there is no second fixed password shared by all reports.
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String owner = Base64.getEncoder().encodeToString(random);
            StandardProtectionPolicy policy = new StandardProtectionPolicy(owner, password, new AccessPermission());
            policy.setEncryptionKeyLength(256);
            policy.setPreferAES(true);
            document.protect(policy);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            byte[] encrypted = output.toByteArray();
            verify(encrypted, password, document.getNumberOfPages());
            return encrypted;
        } finally {
            java.util.Arrays.fill(plain, (byte)0);
        }
    }

    // Reopen the selected document to catch providers that silently cut a file short.
    static void save(android.content.ContentResolver resolver, android.net.Uri file, byte[] encrypted) throws IOException {
        try (OutputStream output = resolver.openOutputStream(file, "wt")) {
            if (output == null) throw new IOException("No output stream");
            output.write(encrypted);
        }
        try (InputStream input = resolver.openInputStream(file)) {
            if (input == null) throw new IOException("No input stream");
            byte[] buffer = new byte[8192];
            int offset = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                for (int index = 0; index < count; index++) {
                    if (offset >= encrypted.length || encrypted[offset++] != buffer[index])
                        throw new IOException("PDF readback differs");
                }
            }
            if (offset != encrypted.length) throw new IOException("Incomplete PDF");
        }
    }

    // Only for reports we draw ourselves. Omit Android's document properties and
    // optional XML metadata before writing the protected copy for the recipient.
    static void removeReportProperties(PDDocument report) {
        // PDFBox also caches the information object after it has been read.
        report.setDocumentInformation(new com.tom_roush.pdfbox.pdmodel.PDDocumentInformation());
        report.getDocument().getTrailer().removeItem(COSName.INFO);
        report.getDocumentCatalog().getCOSObject().removeItem(COSName.METADATA);
        for (PDPage page : report.getPages()) {
            page.getCOSObject().removeItem(COSName.METADATA);
        }
    }

    // Check the saved bytes too, in case a PDF writer adds properties during export.
    private static void verifyReportProperties(PDDocument report) throws IOException {
        if (!report.getDocumentInformation().getMetadataKeys().isEmpty()
                || report.getDocumentCatalog().getMetadata() != null)
            throw new IOException("Unexpected report properties");
        for (PDPage page : report.getPages()) {
            if (page.getMetadata() != null) throw new IOException("Unexpected page properties");
        }
    }

    // Fail before opening the picker if the file opens without its password.
    private static void verify(byte[] bytes, String password, int pages) throws IOException {
        try (PDDocument unexpected = PDDocument.load(bytes)) {
            throw new IOException("PDF did not require a password");
        } catch (InvalidPasswordException expected) {
            // Now check the password the reader will actually use.
        }
        try (PDDocument opened = PDDocument.load(bytes, password)) {
            verifyReportProperties(opened);
            if (!opened.isEncrypted() || opened.getEncryption().getLength() != 256 ||
                    opened.getNumberOfPages() != pages) throw new IOException("PDF verification failed");
        }
    }

    // Android lays out and wraps the report using the phone's fonts.
    // A4 measurements are in points. Break only between complete lines.
    private static byte[] pages(String report) throws IOException {
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        // Some device default fonts draw readable glyphs with missing letters
        // in the PDF text layer. Use the same serif family throughout and
        // keep pairs such as "fi" as separate, searchable characters.
        body.setTypeface(Typeface.SERIF);
        body.setFontFeatureSettings("'liga' 0, 'clig' 0");
        body.setTextSize(12);
        body.setColor(0xff20352f);
        // A final Enter in the editor should never create a blank last page.
        int length = report.length();
        while (length > 0 && Character.isWhitespace(report.charAt(length - 1))) length--;
        StaticLayout layout = StaticLayout.Builder.obtain(report, 0, length, body, 495)
            .setLineSpacing(3, 1).setIncludePad(true).build();
        PdfDocument pdf = new PdfDocument();
        try {
            int line = 0;
            int number = 0;
            while (line < layout.getLineCount()) {
                if (++number > 100) throw new IOException("Too many pages");
                int top = layout.getLineTop(line);
                int end = line;
                while (end < layout.getLineCount() && layout.getLineBottom(end) - top <= 650) end++;
                if (end == line) throw new IOException("Line exceeds page");
                // If just one or two lines would spill over, keep the closing
                // paragraph with some context on the last page.
                int remaining = layout.getLineCount() - end;
                if (remaining > 0 && remaining < 3 && end - line > 6) end -= 3 - remaining;
                PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(595, 842, number).create());
                try {
                    Canvas canvas = page.getCanvas();
                    frame(canvas, number);
                    canvas.save();
                    canvas.translate(50, 105 - top);
                    canvas.clipRect(0, top, 495, layout.getLineTop(end));
                    layout.draw(canvas);
                    canvas.restore();
                } finally {
                    pdf.finishPage(page);
                }
                line = end;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            pdf.writeTo(bytes);
            return bytes.toByteArray();
        } finally {
            pdf.close();
        }
    }

    private static void frame(Canvas canvas, int number) {
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(0xff19634f);
        ink.setTextSize(22);
        ink.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        canvas.drawText("Enchiridion", 50, 68, ink);
        ink.setTypeface(Typeface.SERIF);
        ink.setTextSize(10);
        ink.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("PERSONAL REPORT", 545, 68, ink);
        canvas.drawText("Page " + number, 545, 796, ink);
        ink.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("Private   /   Prepared for discussion", 50, 796, ink);
        ink.setColor(0xffa0bcb0);
        canvas.drawLine(50, 84, 545, 84, ink);
        canvas.drawLine(50, 775, 545, 775, ink);
    }
}
