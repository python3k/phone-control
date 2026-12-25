package local.pcphone;

import java.util.ArrayList;
import java.util.List;

final class DraftStore {

    static final int MAX_CHARS = 4000;
    private static final String MAIN = "draft.main.";
    private static final String THREAD = "draft.thread.";

    interface Storage {
        String get(String key);

        void put(String key, String value);

        void remove(String key);

        Iterable<String> keys();
    }

    private final Storage storage;

    DraftStore(Storage storage) {
        this.storage = storage;
    }

    void save(String sessionId, String text) {
        write(MAIN + sessionId, text);
    }

    String restore(String sessionId) {
        return read(MAIN + sessionId);
    }

    void saveThread(String sessionId, long parentId, String text) {
        write(threadKey(sessionId, parentId), text);
    }

    String restoreThread(String sessionId, long parentId) {
        return read(threadKey(sessionId, parentId));
    }

    List<Long> threadsWithDrafts(String sessionId) {
        List<Long> parents = new ArrayList<>();
        String suffix = "." + sessionId;
        for (String key : storage.keys()) {
            if (!key.startsWith(THREAD) || !key.endsWith(suffix)) {
                continue;
            }
            String parent = key.substring(THREAD.length(), key.length() - suffix.length());
            try {
                parents.add(Long.parseLong(parent));
            } catch (NumberFormatException notThisSession) {
                continue;
            }
        }
        return parents;
    }

    private static String threadKey(String sessionId, long parentId) {
        return THREAD + parentId + "." + sessionId;
    }

    private void write(String key, String text) {
        if (text == null || text.trim().isEmpty()) {
            storage.remove(key);
            return;
        }
        storage.put(key, text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text);
    }

    private String read(String key) {
        String text = storage.get(key);
        return text == null ? "" : text;
    }
}
