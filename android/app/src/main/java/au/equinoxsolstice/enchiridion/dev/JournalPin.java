package au.equinoxsolstice.enchiridion.dev;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Offline app-lock verifier. This does not encrypt journal records. */
final class JournalPin {
    private static final int ITERATIONS = 600_000;
    private static boolean valid(char[] pin) {
        if (pin == null || pin.length < 6 || pin.length > 12) return false;
        for (char c : pin) if (c < '0' || c > '9') return false;
        return true;
    }
    static String create(char[] pin) throws GeneralSecurityException {
        if (!valid(pin)) throw new IllegalArgumentException("Use 6–12 digits.");
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] derived = derive(pin, salt);
        try { return "pbkdf2-sha256$600000$" + Base64.getEncoder().encodeToString(salt)
            + "$" + Base64.getEncoder().encodeToString(derived); }
        finally { Arrays.fill(derived, (byte) 0); }
    }
    static boolean verify(char[] pin, String stored) throws GeneralSecurityException {
        if (!valid(pin) || stored == null || stored.length() > 160) return false;
        byte[] expected = null, actual = null;
        try {
            String[] parts = stored.split("\\$");
            if (parts.length != 4 || !parts[0].equals("pbkdf2-sha256") || !parts[1].equals("600000")) return false;
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            expected = Base64.getDecoder().decode(parts[3]);
            if (salt.length != 16 || expected.length != 32) return false;
            actual = derive(pin, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException damaged) { return false; }
        finally {
            if (expected != null) Arrays.fill(expected, (byte) 0);
            if (actual != null) Arrays.fill(actual, (byte) 0);
        }
    }
    private static byte[] derive(char[] pin, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pin, salt, ITERATIONS, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
}
