package au.equinoxsolstice.enchiridion.dev;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Session-only evidence. A different encrypted file always starts a new check. */
final class BackupVerification {
    private byte[] fingerprint;
    private boolean password, recovery;

    static byte[] fingerprint(byte[] file) throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256").digest(file);
    }

    void record(byte[] checkedFingerprint, boolean useRecovery) {
        if (fingerprint==null || !MessageDigest.isEqual(fingerprint,checkedFingerprint)) {
            password=false;
            recovery=false;
            fingerprint=checkedFingerprint.clone();
        }
        if (useRecovery) recovery=true;
        else password=true;
    }

    boolean passwordVerified() { return password; }
    boolean recoveryVerified() { return recovery; }

    void clear() {
        fingerprint=null;
        password=false;
        recovery=false;
    }
}
