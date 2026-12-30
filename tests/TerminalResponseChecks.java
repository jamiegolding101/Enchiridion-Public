package au.equinoxsolstice.enchiridion.dev;

import java.io.StringReader;
import org.json.JSONArray;
import org.json.JSONObject;

/** No account or network. Only complete, usable model replies may reach the journal. */
public final class TerminalResponseChecks {
    private static String finish(JSONObject response) throws Exception {
        String draft = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"Draft\"}\n\n";
        JSONObject end = new JSONObject().put("type", "response.completed").put("response", response);
        return ChatGptPlanClient.completedText(new StringReader(draft + "data: " + end + "\n\n"), () -> false);
    }

    private static JSONObject completed(Object output) throws Exception {
        return new JSONObject().put("status","completed").put("output",output);
    }

    private static JSONObject message(Object text) throws Exception {
        JSONObject part = new JSONObject().put("type","output_text").put("text",text);
        return new JSONObject().put("type","message").put("content",new JSONArray().put(part));
    }

    private static void reject(JSONObject response) throws Exception {
        try {
            finish(response);
            throw new AssertionError("Unusable result accepted as a final reply");
        } catch (ChatGptPlanProtocol.Failure error) {
            if (!"invalid_response".equals(error.code)) throw error;
        }
    }

    private static void rejectStream(String event, String reason) throws Exception {
        String stream = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"Draft\"}\n\n"
            + "data: " + event + "\n\n"
            + "data: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n";
        try {
            ChatGptPlanClient.completedText(new StringReader(stream), () -> false);
            throw new AssertionError("An invalid event released the draft");
        } catch (ChatGptPlanProtocol.Failure error) {
            if (!reason.equals(error.code)) throw error;
        }
    }

    public static void main(String[] args) throws Exception {
        // Existing Android streams can finish with a metadata-only event.
        if (!finish(completed(new JSONArray())).equals("Draft")) throw new AssertionError("Metadata only");
        if (!finish(completed(new JSONArray().put(message("Final")))).equals("Final"))
            throw new AssertionError("Final text must replace draft text");
        JSONObject refusal = new JSONObject().put("type","refusal").put("refusal","Unavailable");
        reject(completed(new JSONArray().put(message("Text").put("content",new JSONArray().put(refusal)))));
        reject(completed(new JSONArray().put(message("Partial").put("status","incomplete"))));
        reject(completed(new JSONArray().put(message("One")).put(message(JSONObject.NULL))));
        reject(completed(new JSONArray().put(message(""))));
        reject(completed(new JSONArray().put(message(7))));
        reject(completed(new JSONArray().put(JSONObject.NULL)));
        reject(completed(new JSONArray().put(message("One").put("content",new JSONArray()))));
        reject(completed(JSONObject.NULL));
        reject(completed("invalid"));
        reject(completed(new JSONArray()).put("error", new JSONObject()));
        reject(new JSONObject());
        reject(completed(new JSONArray().put(message("Echo").put("role","user"))));
        reject(completed(new JSONArray().put(message("Mixed").put("role",JSONObject.NULL))));
        if (!finish(completed(new JSONArray().put(message("Reply").put("role","assistant")))).equals("Reply"))
            throw new AssertionError("Explicit assistant reply");
        rejectStream("[DONE]", "interrupted_stream");
        rejectStream("{\"type\":\"response.cancelled\"}", "interrupted_stream");
        for (String type : new String[]{"response.refusal.delta","response.refusal.done"})
            rejectStream(new JSONObject().put("type",type).toString(), "invalid_response");
        for (Object bad : new Object[]{JSONObject.NULL, true, "0", 0.5, -1, 256}) {
            JSONObject event = new JSONObject().put("type","response.output_text.delta").put("delta","Example");
            rejectStream(event.put("output_index",bad).toString(), "invalid_response");
        }
        rejectStream("{\"type\":\"response.output_text.done\",\"text\":null}", "invalid_response");
        rejectStream("{\"type\":\"response.output_text.delta\",\"delta\":42}", "invalid_response");
        System.out.println("PASS 28 Android completion and refusal checks");
    }
}
