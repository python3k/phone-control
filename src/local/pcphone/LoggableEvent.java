package local.pcphone;

import org.json.JSONObject;

final class LoggableEvent {

    // Only these fields are logged: events also carry what the user said, typed or photographed.
    private static final String[] FIELDS = {
        "state", "reason", "retake_reason", "where", "code", "what", "by", "on", "active", "wanted", "muted", "ok", "command",
        "id", "kind", "saved", "queued", "parts", "input", "preferred_input", "outcome", "frames", "gated_frames", "phrases",
        "vad_max", "stalls", "silent_ms", "busy_ms", "seconds", "dead_car_input", "car", "link", "mode_held", "input_live", "healthy", "phone_microphone_muted", "ms_since_speech_end",
        "echo_canceller", "mode", "mode_set_by_app", "other_call_recording", "silenced_recordings", "audio_s", "speech_ms",
        "transcribe_s", "accepted", "rejected_because", "final", "user", "from", "level", "width", "height", "bytes"
    };

    private LoggableEvent() {
    }

    static String describe(JSONObject event) {
        String name = event.optString("event");
        if (name.equals("state") || name.equals(AppLogCommand.EVENT)) {
            return null;
        }
        StringBuilder text = new StringBuilder("event=").append(name);
        for (String field : FIELDS) {
            if (event.has(field)) {
                text.append(' ').append(field).append('=').append(event.opt(field));
            }
        }
        if (event.has("text")) {
            text.append(" text_chars=").append(event.optString("text").length());
        }
        if (name.equals("error")) {
            text.append(" message=").append(event.optString("message"));
        }
        return text.toString();
    }
}
