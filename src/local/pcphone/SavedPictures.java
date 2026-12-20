package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class SavedPictures {

    static final class Usage {
        final int files;
        final long bytes;

        Usage(int files, long bytes) {
            this.files = files;
            this.bytes = bytes;
        }
    }

    private static final String FOLDER = "camera-pictures";
    private static final String UNFINISHED = ".part";
    private static final String CLEARED_AT_KEY = "camera_pictures_cleared_at";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SavedPictures() {
    }

    static void inBackground(Runnable work) {
        WORKER.execute(work);
    }

    static void save(Context context, int id, CapturedPhoto photo, Consumer<String> onDone) {
        long takenAtMs = System.currentTimeMillis();
        WORKER.execute(() -> {
            String failure = write(new File(folder(context), photo.nameFor(id, takenAtMs).fileName()), photo);
            MAIN.post(() -> onDone.accept(failure));
        });
    }

    static void findHighestId(Context context, IntConsumer onFound) {
        WORKER.execute(() -> {
            int highest = 0;
            for (File file : list(context)) {
                highest = Math.max(highest, PictureName.parse(file.getName()).id);
            }
            int found = highest;
            MAIN.post(() -> onFound.accept(found));
        });
    }

    static void measure(Context context, Consumer<Usage> onMeasured) {
        WORKER.execute(() -> {
            Usage usage = usage(context);
            MAIN.post(() -> onMeasured.accept(usage));
        });
    }

    static void deleteAll(Context context, Consumer<Usage> onDeleted) {
        WORKER.execute(() -> {
            for (File file : allFiles(context)) {
                file.delete();
            }
            HeldPhoto.discard();
            long clearedAtMs = System.currentTimeMillis();
            settings(context).edit().putLong(CLEARED_AT_KEY, clearedAtMs).commit();
            Usage left = usage(context);
            AppLog.info("all camera pictures deleted, files left=" + left.files);
            MAIN.post(() -> {
                CameraFrames frames = CameraFrames.current;
                if (frames != null) {
                    frames.announceCleared(clearedAtMs);
                }
                onDeleted.accept(left);
            });
        });
    }

    static long clearedAtMs(Context context) {
        return settings(context).getLong(CLEARED_AT_KEY, 0);
    }

    static List<File> list(Context context) {
        List<File> pictures = new ArrayList<>();
        for (File file : allFiles(context)) {
            if (PictureName.parse(file.getName()) != null) {
                pictures.add(file);
            }
        }
        pictures.sort((a, b) -> Integer.compare(PictureName.parse(a.getName()).id, PictureName.parse(b.getName()).id));
        return pictures;
    }

    static CapturedPhoto read(Context context, int id) throws IOException {
        for (File file : list(context)) {
            PictureName name = PictureName.parse(file.getName());
            if (name.id == id) {
                return CapturedPhoto.fromFile(Files.readAllBytes(file.toPath()), name);
            }
        }
        return null;
    }

    private static String write(File target, CapturedPhoto photo) {
        File unfinished = new File(target.getPath() + UNFINISHED);
        try (FileOutputStream out = new FileOutputStream(unfinished)) {
            photo.writeTo(out);
        } catch (IOException e) {
            unfinished.delete();
            return String.valueOf(e.getMessage());
        }
        if (!unfinished.renameTo(target)) {
            unfinished.delete();
            return "the file could not be renamed";
        }
        return null;
    }

    private static Usage usage(Context context) {
        long bytes = 0;
        File[] files = allFiles(context);
        for (File file : files) {
            bytes += file.length();
        }
        return new Usage(files.length, bytes);
    }

    private static File[] allFiles(Context context) {
        File[] files = folder(context).listFiles();
        return files == null ? new File[0] : files;
    }

    private static File folder(Context context) {
        File folder = new File(context.getFilesDir(), FOLDER);
        folder.mkdirs();
        return folder;
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
