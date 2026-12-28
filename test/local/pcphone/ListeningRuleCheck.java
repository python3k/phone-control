package local.pcphone;

public final class ListeningRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("everything allows", true, ListeningRule.wantsToListen(false, false, false));
        expect("muted by the user blocks, also after an AI resume (paused is false)", false, ListeningRule.wantsToListen(true, false, false));
        expect("muted and paused is still blocked", false, ListeningRule.wantsToListen(true, true, false));
        expect("paused by the AI blocks", false, ListeningRule.wantsToListen(false, true, false));
        expect("an active call blocks (the call guard stays)", false, ListeningRule.wantsToListen(false, false, true));
        String rule = read("src/local/pcphone/ListeningRule.java");
        expect("no AI needs to be attached to listen", false, rule.contains("claudeAttached"));
        String service = read("src/local/pcphone/VoiceService.java");
        expect("the service asks the rule without the AI's presence", true,
            service.contains("ListeningRule.wantsToListen(userMuted, paused, callActive())"));
        expect("the microphone switch no longer refuses without a conversation", false,
            service.contains("put(\"where\", \"microphone\").put(\"message\", \"no active conversation\")"));
        expect("the selected tab going offline no longer turns the microphone off", false,
            service.contains("setMicrophone(false, \"the selected conversation went offline\")"));
        expect("losing the AI no longer stops listening", false,
            service.substring(service.indexOf("private void enforceClaudeConnection()"), service.indexOf("private void setRichText(")).contains("stopListeningNow()"));
        expect("speech heard without an AI is kept for the queue", true, service.contains("boolean wanted = !paused;"));
        expect("the call guard still decides callActive", true, service.contains("return callGuard && callWatcher != null && callWatcher.callActive();"));
        expect("the user's mute keeps the open sentence (push-to-talk)", true, ListeningRule.keepsSpeechOnMute(true, false));
        expect("a mute for another reason drops it", false, ListeningRule.keepsSpeechOnMute(false, false));
        expect("a pause drops it", false, ListeningRule.keepsSpeechOnMute(true, true));
        expect("the panel's mic button is the user's mute", true, service.contains("ACTION_TOGGLE_MUTE.equals(action)) {\n            toggleMute(true);"));
        expect("the page's mic switch is the user's mute", true,
            service.contains("setMicrophone(trimmed.endsWith(\"on\"), \"switched in the conversation page\", true);"));
        expect("switching conversations is not", true, service.contains("setMicrophone(false, \"switched to another conversation\");"));
        expect("the user's mute does not clear the text still waiting to be sent", true, service.contains("if (!on && !byUser) {"));
        expect("a kept mute stops the recorder with a flush", true, service.contains("whisperListening.stopKeepingSpeech();"));
        String whisper = read("src/local/pcphone/WhisperListening.java");
        String keeping = whisper.substring(whisper.indexOf("void stopKeepingSpeech()"), whisper.indexOf("void unloadModel()"));
        expect("the flush closes the recorder with flushOnExit", true, keeping.contains("stopRecorder(true);"));
        expect("the flushed sentence goes through submit (minimum speech rule, Whisper)", true,
            whisper.contains("AppLog.info(\"sentence flushed on mute speech_ms=\" + phrase.speechMs());\n            submit(phrase, mine, heardWhileSpeaking);"));
        String submit = whisper.substring(whisper.indexOf("private void submit("), whisper.indexOf("private void probe("));
        expect("the minimum speech rule stays in submit", true, submit.contains("TranscriptGuard.hasEnoughSpeech(phrase.speechMs())"));
        expect("the transcript is not tied to the recorder session, so it arrives after the mute", false,
            submit.contains("postIfCurrent"));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static String read(String path) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, boolean expected, boolean actual) {
        checks++;
        if (expected != actual) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
