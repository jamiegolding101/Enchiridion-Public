package au.equinoxsolstice.enchiridion.dev;
import android.content.SharedPreferences;
import java.lang.reflect.*;
import java.util.*;
public final class JournalPinStoreChecks {
    static Map<String,Object> disk=new HashMap<>(); static boolean commit=true; static int checks;
    static void expect(boolean ok,String label) {if(!ok)throw new AssertionError(label);checks++;}
    static SharedPreferences prefs() {
        return (SharedPreferences)Proxy.newProxyInstance(JournalPinStoreChecks.class.getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)->{
            if(m.getName().equals("contains"))return disk.containsKey(a[0]);
            if(m.getName().startsWith("get"))return disk.getOrDefault(a[0],a[1]);
            if(m.getName().equals("edit")) {
                Map<String,Object> changes=new HashMap<>();
                return Proxy.newProxyInstance(JournalPinStoreChecks.class.getClassLoader(),new Class[]{SharedPreferences.Editor.class},(e,n,b)->{
                    if(n.getName().startsWith("put")){changes.put((String)b[0],b[1]);return e;}
                    if(n.getName().equals("remove")){changes.put((String)b[0],null);return e;}
                    if(n.getName().equals("commit")){if(commit)changes.forEach((k,v)->{if(v==null)disk.remove(k);else disk.put(k,v);});return commit;}
                    throw new AssertionError(n.getName());
                });
            }
            throw new AssertionError(m.getName());
        });
    }
    public static void main(String[] args) throws Exception {
        Class<?> t;
        try{t=Class.forName("au.equinoxsolstice.enchiridion.dev.JournalPinStore");}
        catch(ClassNotFoundException ex){throw new AssertionError("Persistent PIN attempts are not implemented");}
        Constructor<?> ctor=t.getDeclaredConstructor(SharedPreferences.class);
        Object store=ctor.newInstance(prefs());
        Method setup=t.getDeclaredMethod("set",char[].class), verify=t.getDeclaredMethod("verify",char[].class,long.class);
        expect((boolean)setup.invoke(store,(Object)"582691".toCharArray()),"save verifier");
        for(int i=0;i<5;i++)expect(!(boolean)verify.invoke(store,"111111".toCharArray(),1000L),"wrong PIN fails");
        store=ctor.newInstance(prefs());
        JournalPinStore reopened = new JournalPinStore(prefs());
        expect(reopened.remainingSeconds(1001L) == 30, "restart shows the full remaining delay");
        expect(reopened.remainingSeconds(30999L) == 1, "round the final millisecond up");
        expect(reopened.remainingSeconds(31000L) == 0, "ready exactly at the deadline");
        expect(disk.get("pinFailures").equals(5), "reading the wait does not spend attempts");
        expect(!(boolean)verify.invoke(store,"582691".toCharArray(),1001L),"throttle survives new store");
        expect(!(boolean)verify.invoke(store,"582691".toCharArray(),900L),"clock rollback fails closed");
        expect((boolean)verify.invoke(store,"582691".toCharArray(),31001L),"correct PIN after delay");
        commit=false;
        expect(!(boolean)verify.invoke(store,"582691".toCharArray(),40000L),"failed attempt persistence cannot unlock");
        System.out.println("JournalPinStoreChecks: "+checks+" passed");
    }
}
