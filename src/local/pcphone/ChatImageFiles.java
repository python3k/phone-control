package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Set;

// The image files of chat messages, in the app's own storage, one per SHA-256 of its bytes. Written and swept only on
// the conversation store's single thread, so a sweep never races a write; decoded bitmaps are kept in a small cache
// because the chat rebuilds its views on every change.
final class ChatImageFiles {

    private static final String FOLDER = "chat-images";
    private static final LruCache<String, Bitmap> CHAT_BITMAPS = new LruCache<String, Bitmap>(cacheKilobytes()) {
        @Override
        protected int sizeOf(String hash, Bitmap bitmap) {
            return Math.max(1, bitmap.getByteCount() / 1024);
        }
    };

    private ChatImageFiles() {
    }

    static File folder(Context context) {
        return new File(context.getFilesDir(), FOLDER);
    }

    static void write(File folder, Map<String, byte[]> images) {
        if (images.isEmpty()) {
            return;
        }
        if (!folder.isDirectory() && !folder.mkdirs()) {
            AppLog.info("chat images not saved: no folder");
            return;
        }
        for (Map.Entry<String, byte[]> image : images.entrySet()) {
            File target = new File(folder, image.getKey());
            if (target.exists()) {
                continue;
            }
            File temporary = new File(folder, image.getKey() + ".tmp");
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                stream.write(image.getValue());
                stream.getFD().sync();
            } catch (IOException e) {
                AppLog.info("chat image not saved: " + e.getMessage());
                continue;
            }
            if (!temporary.renameTo(target)) {
                AppLog.info("chat image not saved: rename failed");
            }
        }
    }

    static void sweep(File folder, Set<String> named) {
        String[] names = folder.list();
        if (names == null) {
            return;
        }
        int removed = 0;
        for (String name : ChatImages.unused(names, named)) {
            if (new File(folder, name).delete()) {
                removed++;
            }
        }
        if (removed > 0) {
            AppLog.info("chat images removed: " + removed);
        }
    }

    // At most ChatImages.MAX_WIDTH wide; null when the file is gone or does not decode.
    static Bitmap chatBitmap(Context context, String hash) {
        Bitmap cached = CHAT_BITMAPS.get(hash);
        if (cached != null) {
            return cached;
        }
        Bitmap bitmap = decode(new File(folder(context), hash), ChatImages.MAX_WIDTH, ChatImages.MAX_PIXELS);
        if (bitmap != null) {
            CHAT_BITMAPS.put(hash, bitmap);
        }
        return bitmap;
    }

    static Bitmap decode(File file, int maxWidth, long maxPixels) {
        if (!file.isFile()) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = ChatImages.sampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxPixels);
        try {
            return BitmapFactory.decodeFile(file.getPath(), options);
        } catch (OutOfMemoryError e) {
            AppLog.info("chat image too large to show: " + e.getMessage());
            return null;
        }
    }

    private static int cacheKilobytes() {
        return (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 1024 / 6);
    }
}
