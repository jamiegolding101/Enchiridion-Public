package au.equinoxsolstice.enchiridion.dev;
import java.util.*;

public final class JournalQuestionChecks {
    static int checks;
    static void expect(boolean pass, String name) {
        if (!pass) throw new AssertionError(name);
        checks++;
    }
    public static void main(String[] args) throws Exception {
        JournalQuestion question = new JournalQuestion("When was energy higher?", "Daily trackers", "2025-01-01 Energy: 3", "");
        JournalRequests request = question.requests();
        expect(request.count==1 && request.prompt.contains(question.text), "the question must reach the model");
        expect(!request.prompt.contains("Review my Enchiridion journal") && request.prompt.contains("2025-01-01"), "one scoped question, not a whole-journal review");
        List<String> sent=new ArrayList<>();
        request.run((body,index)->{ sent.add(body); return "Synthetic reply"; });
        expect(sent.equals(Collections.singletonList(request.prompt)),"preview is the sole request");
        for(String[] invalid:new String[][]{{"  ","data"},{"why?"," "},{"why?","x".repeat(48000)}}) {
            try { new JournalQuestion(invalid[0],"tracker",invalid[1],"").requests(); throw new AssertionError("blank or oversized input sent"); }
            catch(IllegalArgumentException ok) { checks++; }
        }
        expect(!request.prompt.contains("Previous exchange"),"prior context absent by default");
        JournalQuestion follow=new JournalQuestion("What else?","Earlier answer only","Summary only","Fictional question and reply");
        expect(follow.requests().prompt.contains("Fictional question and reply"),"prior exchange if selected");
        String response="Answer\nOne.\nKey findings\nTwo.\nEvidence\nThree.\nExceptions\nFour.\nFollow-up\nFive?";
        expect(JournalQuestion.sections(response).size()==5,"compact answer sections");
        expect(JournalQuestion.sections("Free response").get("Answer").equals("Free response"),"preserve unstructured answer");
        expect(JournalQuestion.sections("Answer\nA\nAnswer\nB").get("Answer").contains("A"),"never lose duplicate headings");
        String example=JournalQuestion.example().interpretation();
        expect(example.contains("6 of 7") && !example.contains("2024"),"fictional discovery uses no dates");
        System.out.println("PASS "+checks+" Ask My Journal checks");
    }
}
