package local.pcphone;

import android.graphics.Bitmap;

final class PreviewFrame {

    final Bitmap picture;
    final int rotation;

    PreviewFrame(Bitmap picture, int rotation) {
        this.picture = picture;
        this.rotation = rotation;
    }
}
