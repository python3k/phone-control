package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Pattern;

public final class BuildInputsCheck {

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        phoneBuildPinsAndChecksItsInputs();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void phoneBuildPinsAndChecksItsInputs() {
        String script = read("build-phone.sh");
        expect("android.jar source is an official SDK zip", true,
                script.contains("ANDROID_JAR_URL=https://dl.google.com/android/repository/"));
        expect("android.jar zip SHA-256 constant", true, hasHash(script, "ANDROID_JAR_ZIP_SHA256="));
        expect("android.jar SHA-256 constant", true, hasHash(script, "ANDROID_JAR_SHA256="));
        expect("native library SHA-256 constant", true, hasHash(script, "NATIVE_LIB_SHA256=${NATIVE_LIB_SHA256:-"));
        expect("android.jar is checked by its SHA-256", true,
                script.contains("need_sha256 ANDROID_JAR \"$ANDROID_JAR\" \"$ANDROID_JAR_SHA256\""));
        expect("native library is checked by its SHA-256", true,
                script.contains("need_sha256 NATIVE_LIB \"$NATIVE_LIB\" \"$NATIVE_LIB_SHA256\""));
        expect("checks run before anything is built", true,
                script.indexOf("need_sha256 NATIVE_LIB") < script.indexOf("rm -rf \"$OUT\""));
    }

    private static boolean hasHash(String script, String assignment) {
        int at = script.indexOf(assignment);
        return at >= 0 && script.length() >= at + assignment.length() + 64
                && SHA256.matcher(script.substring(at + assignment.length(), at + assignment.length() + 64)).matches();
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
        if (!wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
