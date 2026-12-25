package local.pcphone;

import android.graphics.Bitmap;

final class PreviewFrame {

    final Bitmap picture;
    final int rotation;
    // From ARCore's fixed lens: the chat pane zooms it digitally, where Camera2 frames are zoomed by the camera.
    final boolean fromAr;

    PreviewFrame(Bitmap picture, int rotation, boolean fromAr) {
        this.picture = picture;
        this.rotation = rotation;
        this.fromAr = fromAr;
    }
}
