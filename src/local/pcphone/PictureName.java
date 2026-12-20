package local.pcphone;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PictureName {

    private static final Pattern SHAPE = Pattern.compile("picture-(\\d{1,9})-(0|90|180|270)-(\\d{1,5})x(\\d{1,5})-(\\d{1,15})\\.jpg");

    final int id;
    final int rotationDegrees;
    final int sensorWidth;
    final int sensorHeight;
    final long takenAtMs;

    PictureName(int id, int rotationDegrees, int sensorWidth, int sensorHeight, long takenAtMs) {
        this.id = id;
        this.rotationDegrees = rotationDegrees;
        this.sensorWidth = sensorWidth;
        this.sensorHeight = sensorHeight;
        this.takenAtMs = takenAtMs;
    }

    static PictureName parse(String fileName) {
        Matcher parts = SHAPE.matcher(fileName);
        if (!parts.matches()) {
            return null;
        }
        return new PictureName(Integer.parseInt(parts.group(1)), Integer.parseInt(parts.group(2)),
            Integer.parseInt(parts.group(3)), Integer.parseInt(parts.group(4)), Long.parseLong(parts.group(5)));
    }

    String fileName() {
        return "picture-" + id + "-" + rotationDegrees + "-" + sensorWidth + "x" + sensorHeight + "-" + takenAtMs + ".jpg";
    }
}
