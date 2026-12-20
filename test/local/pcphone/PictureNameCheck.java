package local.pcphone;

public final class PictureNameCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        PictureName name = new PictureName(12, 90, 4032, 3024, 1734700000000L);
        expect("file name", "picture-12-90-4032x3024-1734700000000.jpg", name.fileName());
        PictureName back = PictureName.parse(name.fileName());
        expect("id", 12, back.id);
        expect("rotation", 90, back.rotationDegrees);
        expect("width", 4032, back.sensorWidth);
        expect("height", 3024, back.sensorHeight);
        expect("time", 1734700000000L, back.takenAtMs);
        expect("unfinished file is not a picture", null, PictureName.parse(name.fileName() + ".part"));
        expect("other file is not a picture", null, PictureName.parse("notes.txt"));
        expect("odd rotation is not a picture", null, PictureName.parse("picture-1-45-10x10-1.jpg"));
        expect("a number too large is not a picture", null, PictureName.parse("picture-99999999999-0-10x10-1.jpg"));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (wanted == null ? got != null : !wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
