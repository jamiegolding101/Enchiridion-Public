package au.equinoxsolstice.enchiridion.dev;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.TextView;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Dedicated owner-only build. Never accepts consent, signs in or presses Send. */
public final class OwnerPilot extends Instrumentation {
    private String phase, stage="start";
    private static final String FICTION="Fictional data only. This is not a finding about you.";
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase=args==null?null:args.getString("phase");
        start();
    }
    private volatile String problem;
    private volatile boolean catalogChecked;
    private volatile boolean exchanged;
    private final class Probe extends ChatGptPlanClient {
        @Override Credentials exchange(ChatGptPlanProtocol.Attempt attempt, ChatGptPlanProtocol.Callback callback) throws Exception {
            report("browser callback validated");
            Credentials result=super.exchange(attempt,callback);
            exchanged=true;
            report("identity and plan permissions verified");
            return result;
        }
        @Override JSONArray models(Credentials account) throws Exception {
            List<String> scopes=java.util.Arrays.asList(account.scopes.split("\\s+"));
            if(!ChatGptPlanProtocol.validClient(account.clientId) || !scopes.contains("resource.invoke")
                    || !scopes.contains(ChatGptPlanProtocol.DIRECT_SCOPE))throw new IllegalStateException();
            JSONArray entries=super.models(account);
            JournalChatGpt.Choices choices=new JournalChatGpt.Choices("",entries);
            for(String slug:choices.slugs){
                JSONObject body=ChatGptPlanProtocol.inferenceBody(slug,JournalQuestion.example().interpretation());
                if(body.length()!=4 || body.getBoolean("store") || !body.getBoolean("stream")
                        || !slug.equals(body.getString("model")))throw new IllegalStateException();
            }
            catalogChecked=true;
            return entries;
        }
        @Override String generate(Credentials account, String model, String prompt) throws Exception {
            try {
                if(!"live".equals(phase) || !catalogChecked || !JournalQuestion.example().interpretation().equals(prompt))
                    throw new IllegalStateException();
                if (!getTargetContext().getSharedPreferences("owner-live-check",Context.MODE_PRIVATE)
                        .edit().putBoolean("submitted",true).commit()) throw new IllegalStateException();
                report("fictional request starting");
                return super.generate(account,model,prompt);
            } catch (ChatGptPlanProtocol.Failure failure) {
                // Only internal failure codes and allowlisted structural markers.
                JSONObject shape=new JSONObject(safeDiagnostics());
                problem=failure.code+" HTTP "+shape.optInt("http_status")+" "+shape.optString("transport")+" "+shape.optString("last_event");
                throw failure;
            } catch (Exception failure) {
                problem="transport or parsing failure";
                throw failure;
            }
        }
    }
    private void report(String label) {
        stage=label;
        Bundle state=new Bundle();state.putString("stage",label);sendStatus(1,state);
    }
    private View find(View view,String name) {
        if(view.getVisibility()!=View.VISIBLE) return null;
        if(view instanceof TextView && name.contentEquals(((TextView)view).getText())) return view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View v=find(group.getChildAt(i),name);
                if(v!=null)return v;
            }
        }
        return null;
    }
    private View control(String name) {
        List<View> roots=WindowInspector.getGlobalWindowViews();
        for(int i=roots.size()-1;i>=0;i--){
            View v=find(roots.get(i),name);
            if(v!=null && v.isEnabled())return v;
        }
        return null;
    }
    private void await(String label,boolean click,int seconds) {
        long end=SystemClock.elapsedRealtime()+seconds*1000L;
        boolean[] found={false};
        while(SystemClock.elapsedRealtime()<end){
            runOnMainSync(()->{
                View view=control(label);
                if(view!=null)found[0]=!click || view.performClick();
            });
            if(problem!=null){report(problem);throw new AssertionError();}
            if(found[0]) {waitForIdleSync();return;}
            SystemClock.sleep(400);
        }
        throw new AssertionError();
    }
    private void tap(String label){await(label,true,15);}
    private int replies() throws Exception {
        JSONArray archive=new JSONArray(getTargetContext().getSharedPreferences("ai-summaries",0).getString("summaries","[]"));
        if(archive.length()>0){
            JSONObject last=archive.getJSONObject(archive.length()-1);
            if(!last.optBoolean("fictional") || last.optString("text").trim().isEmpty() || last.has("prompt"))throw new AssertionError();
        }
        return archive.length();
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            if ("seed-trends".equals(phase) || "verify-trends".equals(phase)) {
                stage="Checking T450H sample dates, drafts and recovery status";
                result.putString("checks",TrendJournal.run(c,"seed-trends".equals(phase)));
                finish(Activity.RESULT_OK,result);
                return;
            }
            if(!c.getPackageName().equals("au.equinoxsolstice.enchiridion.owner036")
                    || !java.util.Arrays.asList("live","reopen","config","reauth").contains(phase))throw new AssertionError();
            if(!new JournalData(c).notes.getAll().isEmpty()) throw new AssertionError();
            int prior=replies();
            // Only test metadata. Survives loss of the adb connection during a live check.
            SharedPreferences check=c.getSharedPreferences("owner-live-check",Context.MODE_PRIVATE);
            if ("live".equals(phase) && !check.edit().clear().putInt("before",prior).commit())
                throw new AssertionError();
            JournalActivity activity=(JournalActivity)startActivitySync(new Intent(c,JournalActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            waitForIdleSync();
            runOnMainSync(()->activity.chatFactory=Probe::new);
            if(!new JournalData(c).settings.getBoolean("tourSeen",false))tap("Skip");
            tap("Menu");tap("AI summaries");
            if("reopen".equals(phase)) {
                if(prior==0)throw new AssertionError();
                tap("View summary");await(FICTION,false,15);
                report("fictional reply reopened in new process");
                report("fictional test archive count "+prior);
                if (check.contains("before")) {
                    int growth=prior-check.getInt("before",prior);
                    if (growth==1 && check.getBoolean("submitted",false)) report("verified one new fictional reply since live test");
                    else report("live test has no verified new reply");
                }
            } else {
                if("reauth".equals(phase)){
                    ChatGptAccountStore store=new ChatGptAccountStore(c);
                    String selected=store.activeId();
                    if(selected.isEmpty() || store.registrations().length()!=1)throw new AssertionError();
                    long before=store.revision();
                    tap("Manage ChatGPT accounts");tap("Sign in again");
                    report("waiting for owner to press Continue with ChatGPT");
                    long until=SystemClock.elapsedRealtime()+420000L;
                    while(store.revision()==before && SystemClock.elapsedRealtime()<until)SystemClock.sleep(350);
                    if(!exchanged || store.revision()==before || !selected.equals(store.activeId()))throw new AssertionError();
                    report("original registration reconnected");
                } else report("checking saved connection");
                await("Try a fictional example",true,"live".equals(phase)?600:20);
                report("connected");
                tap("Preview exact text");
                await(JournalQuestion.example().interpretation(),false,15);
                tap("Close");
                if(replies()!=prior)throw new AssertionError();
                report("cancelled preview without saving");
                tap("Try a fictional example");
                tap("Load ChatGPT models");
                report("loading models");
                await("Send to ChatGPT",false,300);
                if(!catalogChecked)throw new AssertionError();
                report("issued client, plan scopes, live catalog and request format verified");
                if(!"live".equals(phase)){
                    tap("Close");
                    if(replies()!=prior || problem!=null)throw new AssertionError();
                    result.putString("checks","Passed "+phase+" without sending");
                    finish(Activity.RESULT_OK,result);return;
                }
                report("waiting for owner to review and send fictional example");
                await(FICTION,false,480);
                if(replies()!=prior+1)throw new AssertionError();
                report("one fictional response saved");
            }
            result.putString("checks","Passed "+phase);
            finish(Activity.RESULT_OK,result);
        } catch(Throwable failure) {
            result.putString("stopped",stage);
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
