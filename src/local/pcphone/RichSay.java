package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.json.JSONException;
import org.json.JSONObject;

// A rich message on the client socket travels as one line: base64 of {"text": markdown, "spoken": explanation}, so its
// newlines cannot break the line protocol. A line that does not decode is shown as its raw text.
final class RichSay {

    final String text;
    final String spoken;

    private RichSay(String text, String spoken) {
        this.text = text;
        this.spoken = spoken;
    }

    static RichSay decode(String encoded) {
        try {
            JSONObject json = new JSONObject(new String(Base64.getDecoder().decode(encoded.trim()), StandardCharsets.UTF_8));
            return new RichSay(json.optString("text", ""), json.optString("spoken", "").trim());
        } catch (IllegalArgumentException | JSONException e) {
            return new RichSay(encoded, "");
        }
    }
}
