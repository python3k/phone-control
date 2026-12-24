package local.pcphone;

final class ScheduledJob {

    final long id;
    final String title;
    final String targetSession;
    final String prompt;
    final boolean enabled;
    final long createdAt;
    final long updatedAt;
    final JobRule rule;

    ScheduledJob(long id, String title, String targetSession, String prompt, boolean enabled, long createdAt, long updatedAt, JobRule rule) {
        this.id = id;
        this.title = title;
        this.targetSession = targetSession;
        this.prompt = prompt;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.rule = rule;
    }

    String firstLineOfPrompt() {
        String trimmed = prompt.trim();
        int newline = trimmed.indexOf('\n');
        return newline < 0 ? trimmed : trimmed.substring(0, newline).trim();
    }

    // The text the session's pcphone listen prints after its [typed] mark.
    String delivered() {
        return "[scheduled job] " + prompt;
    }

    static String problem(String title, String targetSession, String prompt) {
        if (title == null || title.trim().isEmpty()) {
            return "give the job a title";
        }
        if (targetSession == null || targetSession.trim().isEmpty()) {
            return "name the target session";
        }
        if (prompt == null || prompt.trim().isEmpty()) {
            return "write the prompt";
        }
        return null;
    }
}
