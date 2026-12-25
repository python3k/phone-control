package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DraftStoreCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        Map<String, String> saved = new HashMap<>();
        DraftStore drafts = new DraftStore(memory(saved));
        expect("nothing saved gives an empty draft", "", drafts.restore("a"));
        drafts.save("a", "half a sentence");
        drafts.save("b", "other tab");
        expect("draft comes back for its conversation", "half a sentence", drafts.restore("a"));
        expect("each conversation keeps its own draft", "other tab", drafts.restore("b"));
        DraftStore afterRestart = new DraftStore(memory(saved));
        expect("draft survives a new store on the same storage", "half a sentence", afterRestart.restore("a"));
        drafts.save("a", "");
        expect("sending clears the draft", "", drafts.restore("a"));
        expect("cleared draft leaves no key", false, saved.containsKey("draft.main.a"));
        expect("clearing one leaves the other", "other tab", drafts.restore("b"));
        drafts.save("a", "   ");
        expect("blank text is not kept", 0, countMain(saved, "a"));
        char[] long_ = new char[DraftStore.MAX_CHARS + 500];
        Arrays.fill(long_, 'x');
        drafts.save("a", new String(long_));
        expect("a long draft is capped", DraftStore.MAX_CHARS, drafts.restore("a").length());
        drafts.saveThread("a", 42L, "thread reply");
        drafts.saveThread("a", 7L, "another");
        drafts.saveThread("b", 9L, "in b");
        drafts.saveThread("x.a", 5L, "lookalike id");
        expect("thread draft comes back", "thread reply", drafts.restoreThread("a", 42L));
        expect("thread draft is per thread", "", drafts.restoreThread("a", 9L));
        List<Long> threads = drafts.threadsWithDrafts("a");
        Collections.sort(threads);
        expect("threads with drafts are listed per conversation", Arrays.asList(7L, 42L), threads);
        drafts.saveThread("a", 42L, "");
        expect("sending in a thread clears its draft", Collections.singletonList(7L), drafts.threadsWithDrafts("a"));
        expect("main draft untouched by thread drafts", DraftStore.MAX_CHARS, drafts.restore("a").length());
        String activity = new String(Files.readAllBytes(Paths.get("src/local/pcphone/ConversationActivity.java")), StandardCharsets.UTF_8);
        expect("Back hides the app instead of closing the page", true, activity.contains("moveTaskToBack(true);"));
        expect("drafts are saved when the page pauses", true, activity.matches("(?s).*onPause\\(\\) \\{\\s*saveDrafts\\(\\);.*"));
        expect("main draft cleared on send", true, activity.contains("input.setText(\"\");\n        drafts.save(shownSession.id, \"\");"));
        expect("thread draft cleared on send", true, activity.contains("drafts.saveThread(shownSession.id, parentId, \"\");"));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static int countMain(Map<String, String> saved, String sessionId) {
        return saved.containsKey("draft.main." + sessionId) ? 1 : 0;
    }

    private static DraftStore.Storage memory(Map<String, String> saved) {
        return new DraftStore.Storage() {
            @Override
            public String get(String key) {
                return saved.get(key);
            }

            @Override
            public void put(String key, String value) {
                saved.put(key, value);
            }

            @Override
            public void remove(String key) {
                saved.remove(key);
            }

            @Override
            public Iterable<String> keys() {
                return saved.keySet();
            }
        };
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAIL " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
