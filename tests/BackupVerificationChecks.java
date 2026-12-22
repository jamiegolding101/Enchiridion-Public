package au.equinoxsolstice.enchiridion.dev;

/** Host test of the credential status shared by the backup preview screens. */
public final class BackupVerificationChecks {
    private static void check(boolean value,String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        byte[] a=BackupVerification.fingerprint(new byte[]{1,2,3});
        byte[] b=BackupVerification.fingerprint(new byte[]{1,2,4});
        BackupVerification status=new BackupVerification();
        check(!status.passwordVerified() && !status.recoveryVerified(),"new check");
        status.record(a,false);
        check(status.passwordVerified() && !status.recoveryVerified(),"password only");
        status.record(a.clone(),true);
        check(status.passwordVerified() && status.recoveryVerified(),"both for identical file");
        status.record(b,true);
        check(!status.passwordVerified() && status.recoveryVerified(),"changed provider bytes reset password evidence");
        status.record(b,false);
        check(status.passwordVerified() && status.recoveryVerified(),"both in reverse order");
        status.clear();
        check(!status.passwordVerified() && !status.recoveryVerified(),"cancel clears state");
        status.record(a,true);
        status.record(a,true);
        check(!status.passwordVerified() && status.recoveryVerified(),"two recovery checks do not count as password");
        System.out.println("PASS: 7 credential verification state checks");
    }
}
