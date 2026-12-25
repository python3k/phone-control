package local.pcphone;

public final class FocusSpotCheck {

    private static final int BORDER = 6;
    private static final int[] ROTATIONS = {0, 90, 180, 270};
    private static final float[][] IMAGE_POINTS = {{0, 0}, {1, 0}, {0, 1}, {1, 1}, {0.5f, 0.5f}, {0.25f, 0.1f}, {0.8f, 0.7f}};

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        for (int rotation : ROTATIONS) {
            for (float[] point : IMAGE_POINTS) {
                tapFindsImagePoint(rotation, point[0], point[1], 360, 480);
                tapFindsImagePoint(rotation, point[0], point[1], 480, 360);
                tapFindsImagePoint(rotation, point[0], point[1], 300, 300);
            }
        }

        expect("the top left of a picture turned a quarter clockwise is the bottom left of the sensor image", "0.0 1.0", position(tap(6, 6, 372, 492, 360, 480, 90)));
        expect("the top left of a picture turned three quarters is the top right of the sensor image", "1.0 0.0", position(tap(6, 6, 372, 492, 360, 480, 270)));

        FocusSpot middle = FocusSpot.underTouch(540, 500, 1080, 1000, 0, 480, 640, 0);
        expect("chat pane: the middle of the pane is the middle of the picture", "0.5 0.5", position(middle));
        FocusSpot top = FocusSpot.underTouch(540, 0, 1080, 1000, 0, 480, 640, 0);
        expect("chat pane: the top of the pane is the top of the whole picture, nothing cut off", true, top != null && Math.abs(top.downImage) < 0.0001f);
        FocusSpot leftEdge = FocusSpot.underTouch(165, 500, 1080, 1000, 0, 480, 640, 0);
        expect("chat pane: the left edge of the picture sits after the bar", true, leftEdge != null && Math.abs(leftEdge.acrossImage) < 0.0001f);
        expect("chat pane: a tap on the bar beside the picture is ignored", null, FocusSpot.underTouch(100, 500, 1080, 1000, 0, 480, 640, 0));
        PictureFit chatPane = PictureFit.inside(1080, 1000, 0, 480, 640);
        FocusSpot drawnPoint = FocusSpot.underTouch(chatPane.x(0.3f), chatPane.y(0.8f), 1080, 1000, 0, 480, 640, 0);
        expect("chat pane: a tap where a drawing at 0.3, 0.8 sits finds that same picture point", true,
            drawnPoint != null && Math.abs(drawnPoint.acrossImage - 0.3f) < 0.001f && Math.abs(drawnPoint.downImage - 0.8f) < 0.001f);

        expect("a tap on the left border is ignored", null, tap(5, 240, 372, 492, 360, 480, 90));
        expect("a tap on the bottom border is ignored", null, tap(180, 487, 372, 492, 360, 480, 90));
        expect("a tap on the bar above a wide picture is ignored", null, tap(156, 20, 312, 312, 640, 480, 0));
        expect("a tap on the bar below a wide picture is ignored", null, tap(156, 290, 312, 312, 640, 480, 0));
        expect("a tap on the bar beside a tall picture is ignored", null, tap(20, 156, 312, 312, 480, 640, 90));
        expect("a view without room gives nothing", null, tap(5, 5, 12, 12, 480, 640, 90));

        expect("the centre falls on the centre of the array", "1850 1350 300", square(imagePoint(0.5f, 0.5f), 0, 0, 4000, 3000));
        expect("the top left corner is moved inside", "0 0 300", square(imagePoint(0, 0), 0, 0, 4000, 3000));
        expect("the top right corner is moved inside", "3700 0 300", square(imagePoint(1, 0), 0, 0, 4000, 3000));
        expect("the bottom left corner is moved inside", "0 2700 300", square(imagePoint(0, 1), 0, 0, 4000, 3000));
        expect("the bottom right corner is moved inside", "3700 2700 300", square(imagePoint(1, 1), 0, 0, 4000, 3000));
        expect("a wider array is cut at the sides", "500 0 300", square(imagePoint(0, 0), 0, 0, 5000, 3000));
        expect("a taller array is cut above and below", "3700 3200 300", square(imagePoint(1, 1), 0, 0, 4000, 4000));
        expect("a zoomed centre stays the centre", "1925 1425 150", square(imagePoint(0.5f, 0.5f), 1000, 750, 2000, 1500));
        expect("a zoomed corner stays in the zoomed part", "1000 750 150", square(imagePoint(0, 0), 1000, 750, 2000, 1500));

        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void tapFindsImagePoint(int rotation, float across, float down, int roomWidth, int roomHeight) {
        boolean turned = rotation % 180 != 0;
        int pictureWidth = turned ? 480 : 640;
        int pictureHeight = turned ? 640 : 480;
        double radians = Math.toRadians(rotation);
        double fromCentreX = (across - 0.5) * 640;
        double fromCentreY = (down - 0.5) * 480;
        double turnedX = fromCentreX * Math.cos(radians) - fromCentreY * Math.sin(radians);
        double turnedY = fromCentreX * Math.sin(radians) + fromCentreY * Math.cos(radians);
        double scale = Math.min((double) roomWidth / pictureWidth, (double) roomHeight / pictureHeight) * 0.9999;
        float touchX = (float) (BORDER + roomWidth / 2.0 + turnedX * scale);
        float touchY = (float) (BORDER + roomHeight / 2.0 + turnedY * scale);
        FocusSpot found = tap(touchX, touchY, roomWidth + 2 * BORDER, roomHeight + 2 * BORDER, pictureWidth, pictureHeight, rotation);
        boolean close = found != null && Math.abs(found.acrossImage - across) < 0.001 && Math.abs(found.downImage - down) < 0.001;
        String name = "rotation " + rotation + ", point " + across + " " + down + ", room " + roomWidth + "x" + roomHeight;
        expect(name + " (was " + position(found) + ")", true, close);
        if (found == null) {
            return;
        }
        FocusSpot.SensorSquare square = found.onSensor(0, 0, 4080, 3060);
        boolean inside = square.left >= 0 && square.top >= 0 && square.left + square.side <= 4080 && square.top + square.side <= 3060;
        expect(name + " lies inside the array", true, inside);
    }

    private static FocusSpot tap(float x, float y, int viewWidth, int viewHeight, int pictureWidth, int pictureHeight, int rotation) {
        return FocusSpot.underTouch(x, y, viewWidth, viewHeight, BORDER, pictureWidth, pictureHeight, rotation);
    }

    private static FocusSpot imagePoint(float across, float down) {
        return tap(BORDER + across * 640, BORDER + down * 480, 640 + 2 * BORDER, 480 + 2 * BORDER, 640, 480, 0);
    }

    private static String position(FocusSpot spot) {
        return spot == null ? "nothing" : spot.acrossImage + " " + spot.downImage;
    }

    private static String square(FocusSpot spot, int cropLeft, int cropTop, int cropWidth, int cropHeight) {
        FocusSpot.SensorSquare square = spot.onSensor(cropLeft, cropTop, cropWidth, cropHeight);
        return square.left + " " + square.top + " " + square.side;
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
