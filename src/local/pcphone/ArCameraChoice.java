package local.pcphone;

import java.util.Locale;

// Picks among ARCore camera configs of one camera, depth use and CPU image size: the highest frame rate up to MAX_FPS
// first, then the highest lowest rate (a range that may drop to 10 frames a second loses to one that holds 30), then
// for the GL picture the widest texture.
final class ArCameraChoice {

    static final int MAX_FPS = 30;

    private ArCameraChoice() {
    }

    static boolean better(int fpsLower, int fpsUpper, int textureWidth, int bestLower, int bestUpper, int bestTextureWidth, boolean widerTexture) {
        if (fpsUpper != bestUpper) {
            return fpsUpper > bestUpper;
        }
        if (fpsLower != bestLower) {
            return fpsLower > bestLower;
        }
        return widerTexture && textureWidth > bestTextureWidth;
    }

    static String describe(int imageWidth, int imageHeight, int textureWidth, int textureHeight, int fpsLower, int fpsUpper, String depth) {
        return String.format(Locale.ROOT, "image %dx%d texture %dx%d fps %d-%d depth %s", imageWidth, imageHeight, textureWidth, textureHeight, fpsLower, fpsUpper, depth);
    }
}
