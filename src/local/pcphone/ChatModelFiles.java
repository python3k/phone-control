package local.pcphone;

import android.content.Context;
import java.io.File;
import java.util.List;

// Where chat 3D files live: while they arrive, in a folder of their own in the cache (ModelUpload), out of reach of the
// chat image sweep; once their message comes, moved into the chat image folder under their hash, on the conversation
// store's thread, so they are in place before the message that names them and before any later sweep.
final class ChatModelFiles {

    private static final String UPLOADS = "chat-model-uploads";

    private ChatModelFiles() {
    }

    static File uploadFolder(Context context) {
        return new File(context.getCacheDir(), UPLOADS);
    }

    static File file(Context context, String hash) {
        return new File(ChatImageFiles.folder(context), hash);
    }

    // Leftovers of uploads cut off when the app stopped; called before any client connects.
    static void clearUploads(Context context) {
        File[] left = uploadFolder(context).listFiles();
        if (left == null) {
            return;
        }
        for (File file : left) {
            file.delete();
        }
    }

    static void place(File folder, List<ModelUpload.Model> models) {
        for (ModelUpload.Model model : models) {
            File target = new File(folder, model.hash);
            if (target.exists() || (!folder.isDirectory() && !folder.mkdirs())) {
                model.file.delete();
                continue;
            }
            if (!model.file.renameTo(target)) {
                AppLog.info("chat 3D file not saved: rename failed");
                model.file.delete();
            }
        }
    }
}
