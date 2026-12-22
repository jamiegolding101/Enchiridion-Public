package au.equinoxsolstice.enchiridion.dev;
import android.content.SharedPreferences;
import java.io.File;
import java.nio.file.Files;
public class RecoveryCheckTest {
    public static void main(String[] args) throws Exception {
        File dir=Files.createTempDirectory("recovery-check").toFile();
        File file=new File(dir,"sample.enc");
        SharedPreferences[] stores=new SharedPreferences[9];
        for(int i=0;i<stores.length;i++) stores[i]=new RestoreSafetyChecks.Store().prefs;
        RecoveryCheck.run(stores,file);
        for(SharedPreferences s:stores) if(!s.getAll().isEmpty()) throw new AssertionError("Leftover sample data");
        if(!dir.delete()) throw new AssertionError("Leftover files");
        System.out.println("PASS: both restores, damage, conflict and cleanup");
    }
}
