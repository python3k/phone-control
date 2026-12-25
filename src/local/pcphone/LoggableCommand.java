package local.pcphone;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

final class LoggableCommand {

    private static final Set<String> WITH_CONTENT = new HashSet<>(Arrays.asList(
        "say", "type", "click", "hello", "chat-send", "chat-thread", "edit", "job", "draw", "vision-result"));
    private static final Set<String> WITHOUT_CONTENT = new HashSet<>(Arrays.asList(
        "config", "subscribe", "take", "ack", "photo", "pictures", "picture", "audio", "received", "stop", "pause", "resume",
        "pause-speech", "resume-speech", "quit", "whisper-selftest", "capture", "tap", "swipe", "back", "home", "recents", "notifications",
        "read", "shot", "current", "apps", "open", "sessions", "select", "clear-chats", "job-deliver",
        "vision", "translation", "vision-watch", "vision-next", "vision-skip"));

    private LoggableCommand() {
    }

    static String describe(String line) {
        String trimmed = line.trim();
        int space = trimmed.indexOf(' ');
        String name = space < 0 ? trimmed : trimmed.substring(0, space);
        if (WITHOUT_CONTENT.contains(name)) {
            return trimmed;
        }
        int contentLength = trimmed.length() - name.length();
        return WITH_CONTENT.contains(name) ? name + " (" + Math.max(0, contentLength - 1) + " chars)" : "unknown command (" + trimmed.length() + " chars)";
    }
}
