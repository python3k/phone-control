package local.pcphone;

import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class PhotoCommand {

    private static final String DISCARD = "discard";
    private static final String HEAVIER = "more";
    private static final String NEWEST = "newest ";
    private static final Executor ENCODER = Executors.newSingleThreadExecutor();

    private final Consumer<JSONObject> reply;

    PhotoCommand(Consumer<JSONObject> reply) {
        this.reply = reply;
    }

    void run(String argument) {
        String choice = argument.trim();
        try {
            if (choice.isEmpty()) {
                takeNewPhoto();
            } else if (choice.equals(DISCARD)) {
                HeldPhoto.discard();
                reply.accept(answer(true));
            } else if (choice.startsWith(NEWEST)) {
                sendNewest(PhotoLevel.fromCode(choice.substring(NEWEST.length()).trim()));
            } else if (choice.equals(HEAVIER)) {
                sendHeld(HeldPhoto.lastSentLevel().nextHeavier());
            } else {
                sendHeld(PhotoLevel.fromCode(choice));
            }
        } catch (RuntimeException e) {
            fail(String.valueOf(e.getMessage()));
        }
    }

    private void takeNewPhoto() {
        if (!CameraService.modeOn()) {
            fail("camera mode is off, tap the eye on the floating panel to turn it on");
            return;
        }
        CameraService.current.takeNewPhoto(photo -> encodeAndReply(photo, PhotoLevel.SMALL), this::fail);
    }

    private void sendHeld(PhotoLevel level) {
        CapturedPhoto photo = HeldPhoto.fresh();
        if (photo == null) {
            fail("no recent photo, take one first with photo");
            return;
        }
        encodeAndReply(photo, level);
    }

    private void sendNewest(PhotoLevel level) {
        CapturedPhoto photo = HeldPhoto.freshNewest();
        if (photo == null) {
            fail("no recent picture");
            return;
        }
        ENCODER.execute(() -> {
            try {
                reply.accept(encoded(photo, level));
            } catch (OutOfMemoryError e) {
                fail("not enough memory for level " + level.code() + ", use a lighter level");
            }
        });
    }

    private void encodeAndReply(CapturedPhoto photo, PhotoLevel level) {
        ENCODER.execute(() -> {
            try {
                JSONObject answer = encoded(photo, level);
                put(answer, "age_ms", photo.ageMs(SystemClock.elapsedRealtime()));
                HeldPhoto.recordSentLevel(level);
                reply.accept(answer);
            } catch (OutOfMemoryError e) {
                fail("not enough memory for level " + level.code() + ", use a lighter level");
            }
        });
    }

    static JSONObject encoded(CapturedPhoto photo, PhotoLevel level) {
        byte[] jpeg = photo.jpegAt(level);
        PhotoLevel.Dimensions size = photo.sizeAt(level);
        JSONObject answer = answer(true);
        put(answer, "level", level.code());
        put(answer, "source", photo.source().code());
        put(answer, "width", size.width);
        put(answer, "height", size.height);
        put(answer, "bytes", jpeg.length);
        put(answer, "jpeg", Base64.encodeToString(jpeg, Base64.NO_WRAP));
        return answer;
    }

    static JSONObject failure(String message) {
        JSONObject answer = answer(false);
        put(answer, "error", message);
        return answer;
    }

    private void fail(String message) {
        reply.accept(failure(message));
    }

    private static JSONObject answer(boolean ok) {
        JSONObject answer = new JSONObject();
        put(answer, "event", "photo");
        put(answer, "ok", ok);
        return answer;
    }

    private static void put(JSONObject json, String key, Object value) {
        try {
            json.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
