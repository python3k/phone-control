package local.pcphone;

enum PhotoLevel {
    SMALL("small", 640),
    MEDIUM("medium", 1280),
    LARGE("large", 2048),
    FULL("full", Integer.MAX_VALUE);

    static final class Dimensions {
        final int width;
        final int height;

        Dimensions(int width, int height) {
            this.width = width;
            this.height = height;
        }
    }

    private final String code;
    private final int longEdgePixels;

    PhotoLevel(String code, int longEdgePixels) {
        this.code = code;
        this.longEdgePixels = longEdgePixels;
    }

    String code() {
        return code;
    }

    boolean isFull() {
        return this == FULL;
    }

    PhotoLevel nextHeavier() {
        return this == FULL ? FULL : values()[ordinal() + 1];
    }

    static PhotoLevel fromCode(String code) {
        for (PhotoLevel level : values()) {
            if (level.code.equals(code)) {
                return level;
            }
        }
        throw new IllegalArgumentException("unknown level " + code + ", use small, medium, large or full");
    }

    Dimensions scaledSize(int width, int height) {
        int longEdge = Math.max(width, height);
        if (longEdge <= longEdgePixels) {
            return new Dimensions(width, height);
        }
        float ratio = (float) longEdgePixels / longEdge;
        return new Dimensions(Math.max(1, Math.round(width * ratio)), Math.max(1, Math.round(height * ratio)));
    }

    int sampleSize(int width, int height) {
        Dimensions target = scaledSize(width, height);
        int sample = 1;
        while (width / (sample * 2) >= target.width && height / (sample * 2) >= target.height) {
            sample *= 2;
        }
        return sample;
    }
}
