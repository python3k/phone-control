package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The still front view a chat bubble shows for a 3D file: drawn once from the model (ChatModel, azimuth and elevation 0)
// on a worker thread, then kept as a PNG in the cache folder and a few in memory, because the chat rebuilds its
// bubbles on every change and reading a large file again takes seconds.
final class ChatModelStills {

    interface Ready {
        // still is null when the file could not be drawn.
        void ready(Bitmap still);
    }

    static final int HEIGHT_PX = 720;
    static final int MAX_WIDTH_PX = 1080;
    private static final String FOLDER = "chat-model-stills";
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(4);
    private static final Map<String, List<Ready>> WAITING = new HashMap<>();
    private static final ExecutorService DRAWER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ChatModelStills() {
    }

    // The still when it is in memory, else null.
    static Bitmap now(String hash) {
        return CACHE.get(hash);
    }

    // Width over height of the still kept on disk, or 0 when there is none yet.
    static float aspect(Context context, String hash) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file(context, hash).getPath(), bounds);
        return bounds.outWidth > 0 && bounds.outHeight > 0 ? bounds.outWidth / (float) bounds.outHeight : 0f;
    }

    // Called on the main thread; ready runs on the main thread once the still is there (or could not be drawn).
    static void request(Context context, String hash, Ready ready) {
        List<Ready> waiting = WAITING.get(hash);
        if (waiting != null) {
            waiting.add(ready);
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(ready);
        WAITING.put(hash, waiting);
        Context app = context.getApplicationContext();
        DRAWER.execute(() -> {
            Bitmap still = make(app, hash);
            MAIN.post(() -> {
                if (still != null) {
                    CACHE.put(hash, still);
                }
                List<Ready> told = WAITING.remove(hash);
                for (Ready one : told) {
                    one.ready(still);
                }
            });
        });
    }

    private static Bitmap make(Context context, String hash) {
        File kept = file(context, hash);
        Bitmap disk = BitmapFactory.decodeFile(kept.getPath());
        if (disk != null) {
            return disk;
        }
        try {
            long started = System.nanoTime();
            Bitmap still = ChatModel.shared(context, hash).draw(0, 0, HEIGHT_PX, MAX_WIDTH_PX);
            AppLog.info("chat 3D still drawn " + still.getWidth() + "x" + still.getHeight() + " ms=" + (System.nanoTime() - started) / 1_000_000);
            keep(kept, still);
            return still;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            AppLog.info("chat 3D still not drawn: " + e.getMessage());
            return null;
        }
    }

    private static void keep(File target, Bitmap still) {
        File folder = target.getParentFile();
        if (folder == null || (!folder.isDirectory() && !folder.mkdirs())) {
            return;
        }
        File temporary = new File(folder, target.getName() + ".tmp");
        try (FileOutputStream stream = new FileOutputStream(temporary)) {
            still.compress(Bitmap.CompressFormat.PNG, 100, stream);
        } catch (IOException e) {
            temporary.delete();
            return;
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
        }
    }

    private static File file(Context context, String hash) {
        return new File(new File(context.getCacheDir(), FOLDER), hash + ".png");
    }
}
