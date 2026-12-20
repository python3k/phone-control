package local.pcphone;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

final class SavedPicturesCommand {

    private final Context context;
    private final Consumer<JSONObject> reply;

    SavedPicturesCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context;
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals("pictures") || line.startsWith("picture ");
    }

    void run(String line) {
        SavedPictures.inBackground(() -> {
            try {
                reply.accept(line.equals("pictures") ? overview() : picture(line.split("\\s+")));
            } catch (JSONException | IOException | RuntimeException e) {
                reply.accept(PhotoCommand.failure(String.valueOf(e.getMessage())));
            } catch (OutOfMemoryError e) {
                reply.accept(PhotoCommand.failure("not enough memory for this level, use a lighter level"));
            }
        });
    }

    private JSONObject overview() throws JSONException {
        JSONArray pictures = new JSONArray();
        for (File file : SavedPictures.list(context)) {
            PictureName name = PictureName.parse(file.getName());
            pictures.put(new JSONObject().put("id", name.id).put("taken_at", name.takenAtMs).put("bytes", file.length()));
        }
        return new JSONObject().put("event", "pictures").put("cleared_at", SavedPictures.clearedAtMs(context)).put("pictures", pictures);
    }

    private JSONObject picture(String[] words) throws IOException {
        int id = Integer.parseInt(words[1]);
        PhotoLevel level = words.length > 2 ? PhotoLevel.fromCode(words[2]) : PhotoLevel.MEDIUM;
        CapturedPhoto photo = SavedPictures.read(context, id);
        return photo == null ? PhotoCommand.failure("there is no saved picture " + id) : PhotoCommand.encoded(photo, level);
    }
}
