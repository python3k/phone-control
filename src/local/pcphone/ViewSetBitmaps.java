package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Decoded views of view sets, at most the bubble's width. Kept apart from the chat image cache and capped by count: a
// bubble holds only its shown view and the two beside it, and the chat rebuilds its bubbles on every change, so a few
// shared entries spare the redecoding without letting a 48-view set fill the memory.
final class ViewSetBitmaps {

    interface Ready {
        void ready(Bitmap bitmap);
    }

    private static final int CACHED = 6;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(CACHED);
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ViewSetBitmaps() {
    }

    // Null when the file is gone or does not decode.
    static Bitmap now(Context context, String hash) {
        Bitmap cached = CACHE.get(hash);
        if (cached != null) {
            return cached;
        }
        Bitmap bitmap = ChatImageFiles.decode(new File(ChatImageFiles.folder(context), hash), maxWidth(context), ChatImages.MAX_PIXELS);
        if (bitmap != null) {
            CACHE.put(hash, bitmap);
        }
        return bitmap;
    }

    // Decodes off the main thread; ready runs on the main thread, not at all when the image cannot be shown.
    static void prefetch(Context context, String hash, Ready ready) {
        Context app = context.getApplicationContext();
        DECODER.execute(() -> {
            Bitmap bitmap = now(app, hash);
            if (bitmap != null) {
                MAIN.post(() -> ready.ready(bitmap));
            }
        });
    }

    // Width over height of the stored image without decoding it, or 0 when it cannot be read.
    static float aspect(Context context, String hash) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(new File(ChatImageFiles.folder(context), hash).getPath(), bounds);
        return bounds.outWidth > 0 && bounds.outHeight > 0 ? bounds.outWidth / (float) bounds.outHeight : 0f;
    }

    private static int maxWidth(Context context) {
        return Math.min(ChatImages.MAX_WIDTH, context.getResources().getDisplayMetrics().widthPixels);
    }
}
