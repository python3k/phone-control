package local.pcphone;

// The maths of drawing AR with OpenGL, without Android types. The picture is the upright CPU camera image (the sensor
// image turned clockwise by turn degrees), in shares 0..1 across and down; the overlay, the taps and the figures all
// work in it with the CPU image's camera model. ARCore's GPU texture may have another shape and field of view: only
// the part of the picture both show (the window) is drawn, and the pane's fit makes that window cover the pane.
final class GlGeometry {

    private GlGeometry() {
    }

    // The display rotation (0, 90, 180, 270 degrees) that makes ARCore turn the picture by turn: ARCore turns the
    // back camera's image by the sensor orientation minus the display rotation.
    static int turnForDisplay(int sensorOrientation, int displayRotationDegrees) {
        return ((sensorOrientation - displayRotationDegrees) % 360 + 360) % 360;
    }

    // The upright picture's width and height for an image of this size turned by turn.
    static int[] uprightSize(int imageWidth, int imageHeight, int turn) {
        boolean sideways = turn % 180 != 0;
        return sideways ? new int[] {imageHeight, imageWidth} : new int[] {imageWidth, imageHeight};
    }

    // Where the texture's corners (0,0), (1,0), (0,1), (1,1) lie in the sensor image, from where the image's same
    // corners lie in the texture: the mapping between them is affine (scale, shift, maybe a quarter turn or a flip), so
    // it is inverted from three of them. Null when the mapping is degenerate.
    static float[] textureCornersInImage(float[] imageCornersInTexture) {
        double ox = imageCornersInTexture[0];
        double oy = imageCornersInTexture[1];
        double ax = imageCornersInTexture[2] - ox;
        double ay = imageCornersInTexture[3] - oy;
        double bx = imageCornersInTexture[4] - ox;
        double by = imageCornersInTexture[5] - oy;
        double determinant = ax * by - bx * ay;
        if (Math.abs(determinant) < 1e-9) {
            return null;
        }
        float[] corners = {0, 0, 1, 0, 0, 1, 1, 1};
        float[] inImage = new float[8];
        for (int at = 0; at < 8; at += 2) {
            double dx = corners[at] - ox;
            double dy = corners[at + 1] - oy;
            inImage[at] = (float) ((dx * by - bx * dy) / determinant);
            inImage[at + 1] = (float) ((ax * dy - dx * ay) / determinant);
        }
        return inImage;
    }

    // The part of the upright picture the GPU texture also shows: the box around the texture's four corners (given as
    // sensor-image shares, x and y each), cut to the picture. left, top, right, bottom in upright shares; the whole
    // picture when the box is empty.
    static float[] sharedWindow(float[] textureCornersInImage, int turn) {
        double left = Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        for (int at = 0; at + 1 < textureCornersInImage.length; at += 2) {
            double[] upright = ArMath.sensorToUpright(textureCornersInImage[at], textureCornersInImage[at + 1], turn);
            left = Math.min(left, upright[0]);
            right = Math.max(right, upright[0]);
            top = Math.min(top, upright[1]);
            bottom = Math.max(bottom, upright[1]);
        }
        left = Math.max(0, left);
        top = Math.max(0, top);
        right = Math.min(1, right);
        bottom = Math.min(1, bottom);
        if (!(right > left && bottom > top)) {
            return new float[] {0, 0, 1, 1};
        }
        return new float[] {(float) left, (float) top, (float) right, (float) bottom};
    }

    // The window's corners in upright shares: bottom left, bottom right, top left, top right (a triangle strip).
    static float[] windowCorners(float[] window) {
        return new float[] {window[0], window[3], window[2], window[3], window[0], window[1], window[2], window[1]};
    }

    // Upright shares to sensor-image shares, pair by pair.
    static float[] toSensor(float[] uprightPoints, int turn) {
        float[] sensor = new float[uprightPoints.length];
        for (int at = 0; at + 1 < uprightPoints.length; at += 2) {
            double[] point = ArMath.uprightToSensor(uprightPoints[at], uprightPoints[at + 1], turn);
            sensor[at] = (float) point[0];
            sensor[at + 1] = (float) point[1];
        }
        return sensor;
    }

    // How far the values lie outside 0..1 at most; 0 when all are inside.
    static float outsideUnit(float[] values) {
        float outside = 0;
        for (float value : values) {
            outside = Math.max(outside, Math.max(-value, value - 1));
        }
        return outside;
    }

    // The values cut to 0..1, so the texture is never sampled outside itself.
    static float[] clampToUnit(float[] values) {
        float[] clamped = new float[values.length];
        for (int at = 0; at < values.length; at++) {
            clamped[at] = Math.max(0f, Math.min(1f, values[at]));
        }
        return clamped;
    }

    // Upright picture shares to surface pixels through the pane's fit, pair by pair.
    static float[] sharesToPixels(float[] shares, PictureFit fit) {
        float[] pixels = new float[shares.length];
        for (int at = 0; at + 1 < shares.length; at += 2) {
            pixels[at] = fit.x(shares[at]);
            pixels[at + 1] = fit.y(shares[at + 1]);
        }
        return pixels;
    }

    // Surface pixels (y down) to surface NDC (y up), pair by pair.
    static float[] pixelsToNdc(float[] pixels, int surfaceWidth, int surfaceHeight) {
        float[] ndc = new float[pixels.length];
        for (int at = 0; at + 1 < pixels.length; at += 2) {
            ndc[at] = pixels[at] / surfaceWidth * 2 - 1;
            ndc[at + 1] = 1 - pixels[at + 1] / surfaceHeight * 2;
        }
        return ndc;
    }
}
