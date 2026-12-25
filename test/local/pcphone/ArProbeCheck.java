package local.pcphone;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArProbeCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        startsOnlyOnTheExplicitCommand();
        refusesWhileTheCameraViewIsOn();
        stopsByItselfAfterTenMinutes();
        closesSessionAndGlOnStop();
        manifestDeclaresArcore();
        disclosureIsShown();
        buildChecksTheSdk();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void startsOnlyOnTheExplicitCommand() {
        File[] sources = new File("src/local/pcphone").listFiles((dir, name) -> name.endsWith(".java"));
        int probeStarts = 0;
        int probeIntents = 0;
        for (File file : sources) {
            String source = read(file.getPath());
            if (source.contains("ArProbe.start(")) {
                probeStarts++;
                expect("only CameraService starts the probe: " + file.getName(), "CameraService.java", file.getName());
            }
            if (source.contains("setAction(CameraService.ACTION_ARPROBE)")) {
                probeIntents++;
                expect("only the command asks for the probe: " + file.getName(), "ArProbeCommand.java", file.getName());
            }
        }
        expect("one place starts the probe", 1, probeStarts);
        expect("one place asks the service for it", 1, probeIntents);
        String service = read("src/local/pcphone/CameraService.java");
        expect("the service starts it only on its own action", true,
            body(service, "public int onStartCommand(").contains("if (intent != null && ACTION_ARPROBE.equals(intent.getAction())) {\n            return startArProbe();"));
        String command = read("src/local/pcphone/ArProbeCommand.java");
        expect("start is its own word", true, body(command, "void run(String line)").contains("if (choice.equals(\"start\")) {\n                start();"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("the socket command is the only route", 0, count(voice, "ArProbe."));
        expect("dispatched as a command", true, voice.contains("new ArProbeCommand(this, json -> sendTo(out, json)).run(probeLine)"));
        expect("never in onCreate", false, body(voice, "public void onCreate()").contains("ArProbe"));
        expect("not sticky", false, body(service, "private int startArProbe()").contains("START_STICKY;"));
    }

    private static void refusesWhileTheCameraViewIsOn() {
        String start = body(read("src/local/pcphone/ArProbeCommand.java"), "private void start()");
        int busy = start.indexOf("CameraService.modeOn()");
        expect("the command checks the camera view", true, busy >= 0);
        expect("before it starts the service", true, busy >= 0 && busy < start.indexOf("startForegroundService("));
        expect("with a clear error", true, start.contains("failure(CAMERA_BUSY)"));
        String service = read("src/local/pcphone/CameraService.java");
        String probe = body(service, "private int startArProbe()");
        expect("the service checks again", true, probe.contains("boolean cameraViewOn = current == this || live != null;"));
        expect("and refuses", true, probe.contains("ArProbe.refused(ArProbeCommand.CAMERA_BUSY);"));
        expect("refusal comes before the start", true, probe.indexOf("ArProbe.refused(ArProbeCommand.CAMERA_BUSY)") < probe.indexOf("ArProbe.start("));
        expect("the camera view takes the camera back", true,
            body(service, "public int onStartCommand(").contains("ArProbe.stopAndWait(\"the camera view was turned on\")"));
        expect("the service stops it when it stops", true, body(service, "public void onDestroy()").contains("ArProbe.stopAndWait("));
    }

    private static void stopsByItselfAfterTenMinutes() {
        String probe = read("src/local/pcphone/ArProbe.java");
        expect("ten minutes", true, probe.contains("static final long AUTO_STOP_MS = 10 * 60 * 1000;"));
        String loop = body(probe, "private void loop(Session session)");
        expect("the loop checks the time", true, loop.contains("if (now - startedAt >= AUTO_STOP_MS) {"));
        expect("and ends", true, loop.contains("stopReason = \"auto-stop after "));
    }

    private static void closesSessionAndGlOnStop() {
        String probe = read("src/local/pcphone/ArProbe.java");
        String run = body(probe, "public void run()");
        expect("close in finally", true, run.contains("} finally {\n            close(session, gl);"));
        expect("every failure is caught", true, run.contains("catch (Throwable problem)"));
        String close = body(probe, "private static void close(");
        expect("pauses the session", true, close.contains("session.pause();"));
        expect("closes the session", true, close.contains("session.close();"));
        expect("pause before close", true, close.indexOf("session.pause();") < close.indexOf("session.close();"));
        expect("releases EGL", true, close.contains("gl.release();"));
        expect("depth images are closed", true, probe.contains("try (Image depth = frame.acquireDepthImage16Bits())"));
        String gl = read("src/local/pcphone/OffscreenGl.java");
        String release = body(gl, "void release()");
        expect("destroys the surface", true, release.contains("EGL14.eglDestroySurface("));
        expect("destroys the context", true, release.contains("EGL14.eglDestroyContext("));
        expect("binds GLES before the context", true, gl.indexOf("eglBindAPI(EGL14.EGL_OPENGL_ES_API)") < gl.indexOf("eglCreateContext("));
        expect("external texture", true, gl.contains("GLES11Ext.GL_TEXTURE_EXTERNAL_OES"));
        expect("texture set before resume", true, run.indexOf("setCameraTextureName(") < run.indexOf("session.resume()"));
        expect("no install prompt", false, probe.contains("requestInstall"));
    }

    private static void manifestDeclaresArcore() {
        String manifest = read("AndroidManifest.xml");
        expect("ARCore optional", true, manifest.contains("<meta-data android:name=\"com.google.ar.core\" android:value=\"optional\" />"));
        expect("min apk version from the AAR", true,
            manifest.contains("<meta-data android:name=\"com.google.ar.core.min_apk_version\" android:value=\"262630000\" />"));
        int install = manifest.indexOf("android:name=\"com.google.ar.core.InstallActivity\"");
        expect("InstallActivity declared (checkAvailability requires it)", true, install > 0);
        expect("InstallActivity not exported", true, install > 0 && manifest.indexOf("android:exported=\"false\"", install) > install
            && manifest.indexOf("android:exported=\"false\"", install) < manifest.indexOf("/>", install));
        expect("queries ARCore", true, manifest.contains("<package android:name=\"com.google.ar.core\" />"));
        expect("queries the store", true, manifest.contains("<package android:name=\"com.android.vending\" />"));
        expect("no new permission", 13, count(manifest, "<uses-permission "));
    }

    private static void disclosureIsShown() {
        String text = "This application runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the Google Privacy Policy.";
        expect("license screen text", true, read("licenses/arcore.txt").contains(text));
        expect("listed in the app", true, read("src/local/pcphone/Licenses.java").contains("\"arcore.txt\""));
        expect("README", true, read("README.md").replace("\n", " ").contains(text));
    }

    private static void buildChecksTheSdk() {
        String build = read("build-phone.sh");
        expect("records the SHA-256", true, build.contains("ARCORE_SHA256=250533f8e8a3190db715bdb704ae6c757d3fe9dac094690c35351d98ddc4a567"));
        expect("from Google's Maven", true, build.contains("ARCORE_URL=https://dl.google.com/dl/android/maven2/com/google/ar/core/1.58.0/core-1.58.0.aar"));
        expect("both native libraries", true, build.contains("ARCORE_LIBS=\"libarcore_sdk_c.so libarcore_sdk_jni.so\""));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, at + 1);
                }
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(path, e);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (!wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
