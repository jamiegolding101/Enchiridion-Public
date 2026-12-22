package au.equinoxsolstice.enchiridion.dev;
import java.lang.reflect.*;
import java.util.*;
public final class JournalPinChecks {
    static int checks;
    static void expect(boolean ok, String label) { if (!ok) throw new AssertionError(label); checks++; }
    public static void main(String[] args) throws Exception {
        Class<?> type;
        try { type=Class.forName("au.equinoxsolstice.enchiridion.dev.JournalPin"); }
        catch (ClassNotFoundException missing) { throw new AssertionError("Journal PIN verifier is not implemented"); }
        Method create=type.getDeclaredMethod("create",char[].class), verify=type.getDeclaredMethod("verify",char[].class,String.class);
        String one=(String)create.invoke(null,(Object)"582691".toCharArray());
        String two=(String)create.invoke(null,(Object)"582691".toCharArray());
        expect(!one.equals(two),"independent random salts");
        expect(!one.contains("582691"),"no plaintext PIN");
        expect((boolean)verify.invoke(null,"582691".toCharArray(),one),"correct PIN verifies");
        expect(!(boolean)verify.invoke(null,"582692".toCharArray(),one),"wrong PIN rejected");
        expect(!(boolean)verify.invoke(null,"582691".toCharArray(),"damaged"),"corrupt verifier fails closed");
        for(String invalid: new String[]{"12345","1234567890123","12a456","１２３４５６"}) {
            try {create.invoke(null,(Object)invalid.toCharArray());throw new AssertionError("invalid PIN accepted");}
            catch(InvocationTargetException expected) {expect(expected.getCause() instanceof IllegalArgumentException,"6–12 ASCII digits required");}
        }
        System.out.println("JournalPinChecks: "+checks+" passed");
    }
}
