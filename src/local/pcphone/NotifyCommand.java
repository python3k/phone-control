package local.pcphone;

import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

// pcphone notify: the client sends "notify " and a base64 JSON object {title, text, session, priority, tag} or {clear, session}.
final class NotifyCommand {

    static final String PREFIX = "notify ";

    private NotifyCommand() {
    }

    static boolean handles(String line) {
        return line.startsWith(PREFIX);
    }

    static NotifyRequest decode(String line) {
        JSONObject request;
        try {
            request = new JSONObject(new String(Base64.decode(line.substring(PREFIX.length()).trim(), Base64.DEFAULT), StandardCharsets.UTF_8));
        } catch (JSONException | IllegalArgumentException e) {
            throw new IllegalArgumentException("the notify request could not be read");
        }
        Map<String, String> fields = new HashMap<>();
        Iterator<String> keys = request.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!request.isNull(key)) {
                fields.put(key, request.optString(key));
            }
        }
        return NotifyRequest.parse(fields);
    }
}
