package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.json.JSONException;
import org.json.JSONObject;

// A rich message on the client socket travels as one line: base64 of {"text": markdown, "spoken": explanation,
// "thread": id of the thread's first message, "plain": true for text without markdown}, so its newlines cannot break
// the line protocol. A line that does not decode is shown as its raw text.
final class RichSay {

    final String text;
    final String spoken;
    final long thread;
    final boolean plain;

    private RichSay(String text, String spoken, long thread, boolean plain) {
        this.text = text;
        this.spoken = spoken;
        this.thread = thread;
        this.plain = plain;
    }

    static RichSay decode(String encoded) {
        try {
            JSONObject json = new JSONObject(new String(Base64.getDecoder().decode(encoded.trim()), StandardCharsets.UTF_8));
            return new RichSay(json.optString("text", ""), json.optString("spoken", "").trim(),
                json.optLong("thread", SessionDirectory.MAIN_CHAT), json.optBoolean("plain", false));
        } catch (IllegalArgumentException | JSONException e) {
            return new RichSay(encoded, "", SessionDirectory.MAIN_CHAT, false);
        }
    }
}
