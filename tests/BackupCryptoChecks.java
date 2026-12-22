package au.equinoxsolstice.enchiridion.dev;
import java.util.*;
import java.nio.charset.StandardCharsets;
public class BackupCryptoChecks {
    public static void main(String[] args) throws Exception {
        byte[] source="Synthetic journal 🌿 with a private draft".getBytes(StandardCharsets.UTF_8);
        String key=BackupCrypto.newKey(), password="a long fictional passphrase 🐨";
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
