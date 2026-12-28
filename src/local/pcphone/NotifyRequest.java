package local.pcphone;

import java.util.Map;
import java.util.regex.Pattern;

// pcphone notify: what the client sent, checked. Either an alert to show (title, text) or a clear of one shown before.
final class NotifyRequest {

    static final int TITLE_LIMIT = 80;
    static final int TEXT_LIMIT = 1000;
    static final int TAG_LIMIT = 40;
    static final String PRIORITY_REMOVED = "--priority was removed; all alerts are urgent";
    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9._-]+");

    final String title;
    final String text;
    final String session;
    final String tag;
    final String clear;

    private NotifyRequest(String title, String text, String session, String tag, String clear) {
        this.title = title;
        this.text = text;
        this.session = session;
        this.tag = tag;
        this.clear = clear;
    }

    // The alert's place: the same session and key replace each other in place.
    String key() {
        return clear != null ? clear : tag.isEmpty() ? title : tag;
    }

    String content() {
        return title + "\n" + text;
    }

    String chatNote() {
        return "[alert] **" + title + "**\n\n" + text;
    }

    String spokenFrom(String sessionName) {
        return "Alert from " + sessionName + ": " + title;
    }

    static NotifyRequest parse(Map<String, String> fields) {
        if (fields.containsKey("priority")) {
            throw new IllegalArgumentException(PRIORITY_REMOVED);
        }
        String session = fields.getOrDefault("session", "").trim();
        String clear = fields.get("clear");
        if (clear != null) {
            clear = clear.trim().replaceAll("\\s+", " ");
            if (clear.isEmpty()) {
                throw new IllegalArgumentException("--clear needs the tag of the alert, or its title when it had no tag");
            }
            return new NotifyRequest("", "", session, "", clear);
        }
        String title = fields.getOrDefault("title", "").trim().replaceAll("\\s+", " ");
        String text = fields.getOrDefault("text", "").trim();
        if (title.isEmpty()) {
            throw new IllegalArgumentException("give a title: pcphone notify \"TITLE\" \"TEXT\"");
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("give a text after the title (- reads it from stdin)");
        }
        if (title.length() > TITLE_LIMIT) {
            throw new IllegalArgumentException("the title has " + title.length() + " characters; at most " + TITLE_LIMIT);
        }
        if (text.length() > TEXT_LIMIT) {
            throw new IllegalArgumentException("the text has " + text.length() + " characters; at most " + TEXT_LIMIT);
        }
        String tag = fields.getOrDefault("tag", "").trim();
        if (!tag.isEmpty() && (tag.length() > TAG_LIMIT || !TAG.matcher(tag).matches())) {
            throw new IllegalArgumentException("--tag is up to " + TAG_LIMIT + " letters, digits, dots, dashes or underscores");
        }
        return new NotifyRequest(title, text, session, tag, null);
    }
}
