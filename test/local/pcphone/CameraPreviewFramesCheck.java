package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class CameraPreviewFramesCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        intervalBounds();
        sourceChoice();
        frameSize();
        coordinatesMatchThePanes();
        watchLineFields();
        intervalNeverTakesAStillFromThePreviewSource();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void intervalBounds() {
        expect("0 switches the pictures off", true, CameraInterval.allowed(0));
        expect("1 second is the new minimum", true, CameraInterval.allowed(1));
        expect("60 seconds is still the maximum", true, CameraInterval.allowed(60));
        expect("61 is refused", false, CameraInterval.allowed(61));
        expect("negative is refused", false, CameraInterval.allowed(-1));
        expect("the default lies inside", true, CameraInterval.allowed(CameraInterval.DEFAULT_S) && CameraInterval.DEFAULT_S >= CameraInterval.MIN_S);
        String frames = read("src/local/pcphone/CameraFrames.java");
        expect("the 10-minute auto-off stays", true, frames.contains("AUTO_OFF_MS = 10 * 60_000L"));
    }

    private static void sourceChoice() {
        expect("preview by default", CameraSource.PREVIEW, CameraSource.INTERVAL_DEFAULT);
        expect("nothing saved: preview", CameraSource.PREVIEW, CameraSource.forInterval(null));
        expect("saved photo: photo", CameraSource.PHOTO, CameraSource.forInterval("photo"));
        expect("saved preview: preview", CameraSource.PREVIEW, CameraSource.forInterval("preview"));
        expect("unknown saved value: preview", CameraSource.PREVIEW, CameraSource.forInterval("video"));
        expect("unknown code is refused", null, CameraSource.fromCode("Preview"));
        expect("codes are preview and photo", "preview photo", CameraSource.PREVIEW.code() + " " + CameraSource.PHOTO.code());
    }

    private static void frameSize() {
        int[][] phone = {{4000, 3000}, {1920, 1080}, {1440, 1080}, {1280, 960}, {1280, 720}, {1024, 768}, {640, 480}, {320, 240}};
        expect("1280x960 when offered", "1280x960", text(PreviewFrameSize.choose(phone)));
        int[][] no1280 = {{4000, 3000}, {1920, 1440}, {1024, 768}, {640, 480}};
        expect("else the largest 4:3 below 1280", "1024x768", text(PreviewFrameSize.choose(no1280)));
        int[][] onlyLarge = {{4000, 3000}, {1920, 1440}, {1440, 1080}};
        expect("1440x1080 only when nothing smaller", "1440x1080", text(PreviewFrameSize.choose(onlyLarge)));
        int[][] tooLarge = {{4000, 3000}, {1920, 1440}, {1920, 1080}};
        expect("nothing in range: the pane frames", "none", text(PreviewFrameSize.choose(tooLarge)));
        expect("upright in portrait", "960x1280", text(PreviewFrameSize.upright(new int[] {1280, 960}, 90)));
        expect("upright in landscape", "1280x960", text(PreviewFrameSize.upright(new int[] {1280, 960}, 180)));
        PhotoLevel.Dimensions medium = PhotoLevel.MEDIUM.scaledSize(960, 1280);
        expect("camera-watch medium keeps the whole frame", "960x1280", medium.width + "x" + medium.height);
        PhotoLevel.Dimensions small = PhotoLevel.SMALL.scaledSize(960, 1280);
        expect("small halves it", "480x640", small.width + "x" + small.height);
    }

    private static void coordinatesMatchThePanes() {
        PictureFit pane = PictureFit.inside(1080, 1200, 6, 480, 640);
        PictureFit frame = PictureFit.inside(1080, 1200, 6, 960, 1280);
        expect("the frame fits the pane exactly like the pane picture", true,
                pane.left == frame.left && pane.top == frame.top && pane.width == frame.width && pane.height == frame.height);
        expect("a point 0.3,0.7 lands on the same pixel", true, pane.x(0.3f) == frame.x(0.3f) && pane.y(0.7f) == frame.y(0.7f));
        String camera = read("src/local/pcphone/LiveCamera.java");
        String frameBody = method(camera, "private void deliverFrame(");
        expect("the frame turns by the same rotation as the panes", true, frameBody.contains("uprightRotation()"));
        expect("the frame request is the panes' request plus the frame stream", true,
                method(camera, "void takePreviewFrame(").contains("previewRequest();") && method(camera, "void takePreviewFrame(").contains("request.addTarget(frameReader.getSurface())"));
    }

    private static void watchLineFields() {
        String frames = read("src/local/pcphone/CameraFrames.java");
        expect("camera_frame carries the source", true, frames.contains("json.put(\"source\", photo.source().code());"));
        expect("camera_frame keeps width and height", true, frames.contains("json.put(\"width\", size.width);") && frames.contains("json.put(\"height\", size.height);"));
        String photo = read("src/local/pcphone/PhotoCommand.java");
        expect("photo answers carry the source", true, photo.contains("put(answer, \"source\", photo.source().code());"));
        String client = read("client/pcphone.js");
        expect("the camera-watch line keeps its fields and adds the source", true,
                client.contains("{ frame: frame.id, kind: frame.kind, file, width: event.width, height: event.height, source: frame.source || event.source }"));
        expect("pcphone photo prints the source", true, client.contains("age_ms: event.age_ms, source: event.source }"));
        String captured = read("src/local/pcphone/CapturedPhoto.java");
        expect("saved pictures are stills", true, captured.contains("name.rotationDegrees, 0, CameraSource.PHOTO)"));
        String camera = read("src/local/pcphone/LiveCamera.java");
        expect("stills say photo", true, method(camera, "private void deliverJpeg(").contains("CameraSource.PHOTO"));
        expect("preview frames say preview", true, method(camera, "private void deliverFrame(").contains("CameraSource.PREVIEW"));
    }

    private static void intervalNeverTakesAStillFromThePreviewSource() {
        String frames = read("src/local/pcphone/CameraFrames.java");
        String interval = method(frames, "private void takeIntervalFrame(");
        expect("the interval asks for its chosen source", true, interval.contains("service.takePicture(intervalSource,"));
        expect("the interval does not call the still path itself", false, interval.contains("takeNewPhoto"));
        expect("the snapshot stays a still", true, method(frames, "private void attemptSnapshot(").contains("service.takeNewPhoto("));
        String service = read("src/local/pcphone/CameraService.java");
        String take = method(service, "private void capture(");
        expect("preview goes to the preview frame", true, take.contains("if (source == CameraSource.PREVIEW) {\n                live.takePreviewFrame("));
        expect("takeNewPhoto is a still", true, method(service, "void takeNewPhoto(").contains("capture(CameraSource.PHOTO, true,"));
        String command = read("src/local/pcphone/PhotoCommand.java");
        expect("pcphone photo takes a still", true, command.contains("CameraService.current.takeNewPhoto("));
        String camera = read("src/local/pcphone/LiveCamera.java");
        String preview = method(camera, "void takePreviewFrame(") + method(camera, "private void deliverFrame(") + method(camera, "private void deliverPaneFrame(");
        expect("the preview path never makes a still capture", false, preview.contains("requestStill") || preview.contains("TEMPLATE_STILL_CAPTURE") || preview.contains("jpegReader"));
        expect("the preview path never waits for focus", false, preview.contains("stillWaitsForScan") || preview.contains("CONTROL_AF_TRIGGER"));
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String text(int[] size) {
        return size == null ? "none" : size[0] + "x" + size[1];
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        boolean same = wanted == null ? actual == null : wanted.equals(actual);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
