package local.pcphone;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

final class AccessToken {

    private static final String FILE_NAME = "token";
    private static final String AUTH_PREFIX = "auth ";

    private final File file;

    AccessToken(Context context) {
        this.file = new File(context.getFilesDir(), FILE_NAME);
    }

    void storeIfMissing(String token) throws IOException {
        if (file.exists() || token.isEmpty()) {
            return;
        }
        Files.write(file.toPath(), token.getBytes(StandardCharsets.UTF_8));
    }

    boolean accepts(String firstLine) throws IOException {
        if (firstLine == null || !firstLine.startsWith(AUTH_PREFIX) || !file.exists()) {
            return false;
        }
        byte[] expected = Files.readAllBytes(file.toPath());
        byte[] provided = firstLine.substring(AUTH_PREFIX.length()).trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, provided);
    }
}
