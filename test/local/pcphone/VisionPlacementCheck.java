package local.pcphone;

public final class VisionPlacementCheck {

    private static int checks;
    private static int failures;
    private static final double TAN = 0.6;
    private static final StationaryPlacement PLACEMENT = new StationaryPlacement();

    public static void main(String[] arguments) {
        facingNorth();
        roundTrip();
        turningRight();
        behindCamera();
        landscape();
        fieldOfView();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // Portrait, upright, the camera looking north and turned yawDegrees to the right (east). Device axes in world
    // (east, north, up): x right, y up, z towards the user.
    private static double[] portraitYaw(double yawDegrees) {
        double a = Math.toRadians(yawDegrees);
        double[] x = {Math.cos(a), -Math.sin(a), 0};
        double[] y = {0, 0, 1};
        double[] z = {-Math.sin(a), -Math.cos(a), 0};
        return columns(x, y, z);
    }

    // Landscape with the phone's top to the left: device x points up, y west, z south (camera north).
    private static double[] landscapeLeft() {
        return columns(new double[] {0, 0, 1}, new double[] {-1, 0, 0}, new double[] {0, -1, 0});
    }

    private static double[] columns(double[] x, double[] y, double[] z) {
        return new double[] {x[0], y[0], z[0], x[1], y[1], z[1], x[2], y[2], z[2]};
    }

    private static CapturePose pose(double[] rotation, int turn, int width, int height) {
        return new CapturePose(rotation, turn, CameraFovFixture.of(TAN), width, height, 0, null, 0);
    }

    private static void facingNorth() {
        CapturePose pose = pose(portraitYaw(0), 0, 960, 1280);
        Sighting centre = PLACEMENT.sight(new VisionBox(0.45, 0.45, 0.1, 0.1), pose);
        near("the picture centre looks north", 0, centre.yawDegrees(), 0.01);
        near("level", 0, centre.pitchDegrees(), 0.01);
        Sighting right = PLACEMENT.sight(new VisionBox(0.95, 0.45, 0.05, 0.1), pose);
        double tanWidth = TAN * 960 / 1280;
        near("the right edge is half the width's view angle east", Math.toDegrees(Math.atan(tanWidth * 0.95)), right.yawDegrees(), 0.01);
        Sighting top = PLACEMENT.sight(new VisionBox(0.45, 0.0, 0.1, 0.1), pose);
        expect("a point high in the picture looks up", true, top.pitchDegrees() > 20);
        near("angular width of the centre box", 2 * Math.toDegrees(Math.atan(0.1 * tanWidth)), centre.widthDegrees(), 0.05);
    }

    private static void roundTrip() {
        CapturePose pose = pose(portraitYaw(17), 0, 960, 1280);
        VisionBox box = new VisionBox(0.2, 0.3, 0.25, 0.1);
        VisionBox back = PLACEMENT.place(PLACEMENT.sight(box, pose), pose);
        near("round trip x", box.x, back.x, 1e-6);
        near("round trip y", box.y, back.y, 1e-6);
        near("round trip w", box.w, back.w, 1e-6);
        near("round trip h", box.h, back.h, 1e-6);
        CapturePose wide = pose(landscapeLeft(), 270, 1280, 960);
        VisionBox landscapeBack = PLACEMENT.place(PLACEMENT.sight(box, wide), wide);
        near("round trip in landscape", box.x, landscapeBack.x, 1e-6);
        near("round trip in landscape, y", box.y, landscapeBack.y, 1e-6);
    }

    private static void turningRight() {
        CapturePose first = pose(portraitYaw(0), 0, 960, 1280);
        Sighting seen = PLACEMENT.sight(new VisionBox(0.45, 0.45, 0.1, 0.1), first);
        CapturePose turned = pose(portraitYaw(10), 0, 960, 1280);
        VisionBox now = PLACEMENT.place(seen, turned);
        double tanWidth = TAN * 960 / 1280;
        near("turned 10 degrees right, the object moves left", 0.5 - Math.tan(Math.toRadians(10)) / (2 * tanWidth), now.centreX(), 1e-6);
        near("and stays at the same height", 0.5, now.centreY(), 1e-6);
        expect("turned far right it leaves the picture", null, PLACEMENT.place(seen, pose(portraitYaw(60), 0, 960, 1280)));
    }

    private static void behindCamera() {
        Sighting seen = PLACEMENT.sight(new VisionBox(0.45, 0.45, 0.1, 0.1), pose(portraitYaw(0), 0, 960, 1280));
        expect("an object behind the camera is not placed", null, PLACEMENT.place(seen, pose(portraitYaw(180), 0, 960, 1280)));
        expect("nor at 90 degrees", null, PLACEMENT.place(seen, pose(portraitYaw(90), 0, 960, 1280)));
        expect("the raw point behind is rejected", null, StationaryPlacement.point(new double[] {0, -1, 0}, pose(portraitYaw(0), 0, 960, 1280)));
    }

    private static void landscape() {
        CapturePose wide = pose(landscapeLeft(), 270, 1280, 960);
        Sighting top = PLACEMENT.sight(new VisionBox(0.45, 0.1, 0.1, 0.1), wide);
        expect("landscape: the top of the upright picture looks up", true, top.pitchDegrees() > 10);
        near("landscape: the top centre stays north", 0, top.yawDegrees() > 180 ? top.yawDegrees() - 360 : top.yawDegrees(), 0.01);
        Sighting right = PLACEMENT.sight(new VisionBox(0.85, 0.45, 0.1, 0.1), wide);
        expect("landscape: the right of the picture looks east", true, right.yawDegrees() > 10 && right.yawDegrees() < 90);
        Sighting centre = PLACEMENT.sight(new VisionBox(0.45, 0.45, 0.1, 0.1), wide);
        VisionBox inPortrait = PLACEMENT.place(centre, pose(portraitYaw(0), 0, 960, 1280));
        near("seen in landscape, shown in portrait at the centre", 0.5, inPortrait.centreX(), 1e-6);
        near("and at mid height", 0.5, inPortrait.centreY(), 1e-6);
    }

    private static void fieldOfView() {
        CameraFov fov = CameraFov.fromCamera(5.4, 7.0, 5.25, 1, CameraLens.WIDE);
        near("long side tangent from focal length and sensor", 7.0 / (2 * 5.4), fov.tanHalfLong, 1e-9);
        expect("measured from the camera", CameraFov.FROM_CAMERA, fov.source);
        near("portrait picture: width is the short side", fov.tanHalfLong * 0.75, fov.tanHalfWidth(960, 1280), 1e-9);
        near("portrait picture: height is the long side", fov.tanHalfLong, fov.tanHalfHeight(960, 1280), 1e-9);
        CameraFov tele = CameraFov.fromCamera(5.4, 7.0, 5.25, 3, CameraLens.TELE);
        near("tele zoom narrows the view", fov.tanHalfLong / 3, tele.tanHalfLong, 1e-9);
        CameraFov missing = CameraFov.fromCamera(0, 0, 0, 1, CameraLens.WIDE);
        expect("no focal length: assumed", CameraFov.ASSUMED, missing.source);
        expect("assumed main lens about 70 degrees across the long side", true, missing.longSideDegrees() > 65 && missing.longSideDegrees() < 75);
        expect("assumed ultra-wide wider", true, CameraFov.assumed(CameraLens.ULTRA_WIDE).tanHalfLong > missing.tanHalfLong);
        near("turn between orientations", 10, Vectors.turnDegrees(portraitYaw(0), portraitYaw(10)), 1e-6);
    }

    private static void near(String name, double wanted, double actual, double tolerance) {
        checks++;
        if (Double.isNaN(actual) || Math.abs(wanted - actual) > tolerance) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}

final class CameraFovFixture {

    private CameraFovFixture() {
    }

    // A lens whose long side tangent is tan: focal length 1 mm, long side 2 * tan mm.
    static CameraFov of(double tan) {
        return CameraFov.fromCamera(1, 2 * tan, 1.5 * tan, 1, CameraLens.WIDE);
    }
}
