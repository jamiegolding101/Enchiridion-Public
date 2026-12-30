package au.equinoxsolstice.enchiridion.dev;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Version 1: magic, salt, two wrapped file keys and sealed content. Each
 * GCM block carries a fresh 12-byte IV and 16-byte tag. No device secrets. */
final class BackupCrypto {
    static final int LIMIT = 8 * 1024 * 1024;
    private static final int MAGIC = 0x454E4301, PREFIX = 20, WRAPPED = 60;
    private static final int HEADER = PREFIX + 2 * WRAPPED;
    private static final SecureRandom RNG = new SecureRandom();

    private static byte[] random(int size) {
        byte[] value = new byte[size]; RNG.nextBytes(value); return value;
    }

    static String newKey() {
        StringBuilder text = new StringBuilder();
        for (byte b : random(16)) {
            if (text.length() % 5 == 4) text.append('-');
            text.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        }
        return text.toString();
    }

    private static byte[] recovery(char[] chars) throws GeneralSecurityException {
        byte[] secret = new byte[16]; int count = 0;
        try {
            for (char c : chars) {
                if (c == '-' || Character.isWhitespace(c)) continue;
                int n = Character.digit(c,16);
                if (n < 0 || count >= 32) throw new GeneralSecurityException();
                secret[count/2] |= (byte)(n << (count % 2 == 0 ? 4 : 0)); count++;
            }
            if (count != 32) throw new GeneralSecurityException();
            return MessageDigest.getInstance("SHA-256").digest(secret);
        } finally { Arrays.fill(secret,(byte)0); }
    }

    private static byte[] password(char[] chars, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(chars, salt, 600000, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }

    private static byte[] block(boolean seal, byte[] input, byte[] key, byte[] aad) throws GeneralSecurityException {
        byte[] iv = seal ? random(12) : Arrays.copyOf(input,12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(seal ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
            new SecretKeySpec(key,"AES"), new GCMParameterSpec(128,iv));
        cipher.updateAAD(aad);
        if (!seal) return cipher.doFinal(input,12,input.length-12);
        byte[] encrypted = cipher.doFinal(input);
        return ByteBuffer.allocate(12+encrypted.length).put(iv).put(encrypted).array();
    }

    static byte[] seal(byte[] content, char[] pass, String recoveryKey) throws GeneralSecurityException {
        if (pass.length < 12 || content.length > LIMIT-HEADER-28) throw new GeneralSecurityException();
        byte[] fileKey = random(32);
        try {
            return encryptJournal(content, fileKey, header(pass, recoveryKey, fileKey));
        } finally { Arrays.fill(fileKey, (byte)0); }
    }

    private static byte[] encryptJournal(byte[] content, byte[] fileKey, byte[] header) throws GeneralSecurityException {
        if (header.length != HEADER || content.length > LIMIT - HEADER - 28) throw new GeneralSecurityException();
        return ByteBuffer.allocate(HEADER + 28 + content.length).put(header)
            .put(block(true, content, fileKey, header)).array();
    }

    private static byte[] header(char[] pass, String recoveryKey, byte[] fileKey) throws GeneralSecurityException {
        if (pass.length < 12) throw new GeneralSecurityException();
        byte[] salt = random(16), wrapping = null, recoveryWrapping = null;
        char[] recoveryChars = recoveryKey.toCharArray();
        try {
            wrapping = password(pass,salt);
            recoveryWrapping = recovery(recoveryChars);
            ByteBuffer buffer = ByteBuffer.allocate(HEADER);
            buffer.putInt(MAGIC).put(salt);
            byte[] prefix = Arrays.copyOf(buffer.array(),PREFIX);
            buffer.put(block(true,fileKey,wrapping,prefix));
            buffer.put(block(true,fileKey,recoveryWrapping,prefix));
            return buffer.array();
        } finally {
            if (wrapping != null) Arrays.fill(wrapping,(byte)0);
            if (recoveryWrapping != null) Arrays.fill(recoveryWrapping,(byte)0);
            Arrays.fill(recoveryChars,(char)0);
        }
    }

    // A header contains only the portable file format's salt and two encrypted copies
    // of a fresh file key. Verify BOTH before saving it. No journal is captured here.
    static byte[] prepareHeader(char[] pass, String recoveryKey) throws GeneralSecurityException {
        byte[] candidate = beginHeader(pass, recoveryKey);
        return checkHeader(candidate, pass, recoveryKey);
    }

    // Stage one creates the exact same portable format as a manual backup.
    // A candidate is never ready for use until checkHeader also succeeds.
    static byte[] beginHeader(char[] pass, String recoveryKey) throws GeneralSecurityException {
        byte[] fileKey = random(32);
        char[] recovery = recoveryKey.toCharArray();
        try {
            byte[] prepared = header(pass, recoveryKey, fileKey);
            verifyFileKey(prepared, fileKey, recovery, true);
            return prepared;
        } finally {
            Arrays.fill(fileKey, (byte)0);
            Arrays.fill(recovery, (char)0);
        }
    }

    // Resume without storing a plaintext file key. Both credentials must
    // recover the same key, including after Android restarts the process.
    static byte[] checkHeader(byte[] candidate, char[] pass, String recoveryKey) throws GeneralSecurityException {
        if (candidate.length != HEADER || ByteBuffer.wrap(candidate).getInt() != MAGIC)
            throw new GeneralSecurityException();
        char[] recovery = recoveryKey.toCharArray();
        byte[] expected = null;
        try {
            expected = unwrap(candidate, recovery, true);
            verifyFileKey(candidate, expected, pass, false);
            return candidate;
        } finally {
            if (expected != null) Arrays.fill(expected, (byte)0);
            Arrays.fill(recovery, (char)0);
        }
    }

    private static void verifyFileKey(byte[] header, byte[] expected, char[] secret, boolean useRecovery)
            throws GeneralSecurityException {
        byte[] actual = unwrap(header, secret, useRecovery);
        try {
            if (!MessageDigest.isEqual(expected, actual)) throw new GeneralSecurityException();
        } finally { Arrays.fill(actual, (byte)0); }
    }

    // The caller authenticates the complete prepared header with Android Keystore
    // and consumes it durably before use. Both routes were checked against the same key.
    static byte[] sealPrepared(byte[] content, byte[] prepared, char[] recoveryKey) throws GeneralSecurityException {
        if (prepared.length != HEADER || ByteBuffer.wrap(prepared).getInt() != MAGIC)
            throw new GeneralSecurityException();
        byte[] fileKey = unwrap(prepared, recoveryKey, true);
        try {
            byte[] sealed = encryptJournal(content, fileKey, prepared);
            verifyContent(content, sealed, recoveryKey, true);
            return sealed;
        } finally { Arrays.fill(fileKey, (byte)0); }
    }

    /** Never offer a newly sealed file until both independent unlock paths agree. */
    static byte[] sealChecked(byte[] content, char[] pass, String recoveryKey) throws GeneralSecurityException {
        byte[] sealed=seal(content,pass,recoveryKey);
        char[] key=recoveryKey.toCharArray();
        try {
            verifyContent(content,sealed,pass,false);
            verifyContent(content,sealed,key,true);
            return sealed;
        } finally { Arrays.fill(key,(char)0); }
    }

    private static void verifyContent(byte[] expected,byte[] sealed,char[] secret,boolean recovery) throws GeneralSecurityException {
        byte[] opened=open(sealed,secret,recovery);
        try {
            if (!MessageDigest.isEqual(expected,opened)) throw new GeneralSecurityException();
        } finally { Arrays.fill(opened,(byte)0); }
    }

    static byte[] open(byte[] data, char[] secret, boolean useRecovery) throws GeneralSecurityException {
        if (data.length < HEADER+28 || data.length > LIMIT || ByteBuffer.wrap(data).getInt()!=MAGIC)
            throw new GeneralSecurityException();
        byte[] fileKey = unwrap(data, secret, useRecovery);
        try {
            return block(false,Arrays.copyOfRange(data,HEADER,data.length),fileKey,Arrays.copyOf(data,HEADER));
        } finally { Arrays.fill(fileKey,(byte)0); }
    }

    private static byte[] unwrap(byte[] data, char[] secret, boolean useRecovery) throws GeneralSecurityException {
        int off = PREFIX + (useRecovery ? WRAPPED : 0);
        byte[] wrapping = useRecovery ? recovery(secret) : password(secret,Arrays.copyOfRange(data,4,PREFIX));
        try {
            return block(false,Arrays.copyOfRange(data,off,off+WRAPPED),wrapping,Arrays.copyOf(data,PREFIX));
        } finally {
            Arrays.fill(wrapping,(byte)0);
        }
    }
}
