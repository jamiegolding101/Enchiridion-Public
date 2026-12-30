package au.equinoxsolstice.enchiridion.dev;
import java.util.*;
import java.nio.charset.StandardCharsets;
public class BackupCryptoChecks {
    public static void main(String[] args) throws Exception {
        byte[] source="Synthetic journal 🌿 with a private draft".getBytes(StandardCharsets.UTF_8);
        String key=BackupCrypto.newKey(), password="a long fictional passphrase 🐨";
        byte[] candidate = BackupCrypto.beginHeader(password.toCharArray(), key);
        byte[] resumed = BackupCrypto.checkHeader(candidate.clone(), password.toCharArray(), key);
        if (!Arrays.equals(candidate, resumed)) throw new AssertionError("restart changed the header");
        for (String problem : new String[]{"password","key","damaged","short"}) {
            byte[] copy = Arrays.copyOf(candidate, problem.equals("short") ? 40 : candidate.length);
            if (problem.equals("damaged")) copy[30] ^= 1;
            try {
                BackupCrypto.checkHeader(copy, (problem.equals("password") ? "incorrect password" : password).toCharArray(),
                    problem.equals("key") ? BackupCrypto.newKey() : key);
                throw new AssertionError("accepted " + problem);
            } catch (java.security.GeneralSecurityException expected) { /* leave the original file alone */ }
        }
        System.out.println("PASS: resumed preparation and four rejected intermediate states");
        byte[] prepared = BackupCrypto.prepareHeader(password.toCharArray(), key);
        if (prepared.length != 140 || Arrays.equals(prepared, BackupCrypto.prepareHeader(password.toCharArray(), key)))
            throw new AssertionError("expected fresh version-one headers");
        byte[] latest = BackupCrypto.sealPrepared(source, prepared, key.toCharArray());
        if (!Arrays.equals(source, BackupCrypto.open(latest, password.toCharArray(), false))
                || !Arrays.equals(source, BackupCrypto.open(latest, key.toCharArray(), true)))
            throw new AssertionError("existing readers must recover the current journal");
        reject(latest, "wrong password", false);
        reject(latest, BackupCrypto.newKey(), true);
        System.out.println("PASS: preverified header, fresh keys and unchanged portable readers");
        byte[] data=BackupCrypto.sealChecked(source,password.toCharArray(),key);
        if (new String(data,StandardCharsets.ISO_8859_1).contains("Synthetic")) throw new AssertionError();
        if (!Arrays.equals(source, BackupCrypto.open(data,password.toCharArray(),false))) throw new AssertionError();
        if (!Arrays.equals(source, BackupCrypto.open(data,key.toCharArray(),true))) throw new AssertionError();
        if (Arrays.equals(data,BackupCrypto.seal(source,password.toCharArray(),key))) throw new AssertionError();
        reject(data,"a different passphrase",false);
        reject(data,BackupCrypto.newKey(),true);
        reject(Arrays.copyOf(data,data.length-1),key,true);
        for(int index:new int[]{0,10,32,96,140,data.length-1}){
            byte[] changed=data.clone(); changed[index]^=1;
            reject(changed,key,true);
            reject(changed,password,false);
        }
        try { BackupCrypto.sealChecked(source,password.toCharArray(),"invalid");throw new AssertionError("invalid recovery key accepted"); }
        catch (java.security.GeneralSecurityException expected) { }
        System.out.println("PASS: two independent unlock methods, fresh randomness, wrong secrets, tampering and truncation");
    }
    static void reject(byte[] data,String secret,boolean key) throws Exception {
        try { BackupCrypto.open(data,secret.toCharArray(),key);throw new AssertionError("invalid backup accepted"); }
        catch (java.security.GeneralSecurityException expected) { }
    }
}
