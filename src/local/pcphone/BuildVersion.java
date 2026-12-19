package local.pcphone;

import android.content.Context;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class BuildVersion {

    static final String ASSET = "build_version.txt";
    static final String UNKNOWN = "unknown";
    private static String cached;

    private BuildVersion() {
    }

    static String of(Context context) {
        if (cached == null) {
            cached = read(context);
        }
        return cached;
    }

    private static String read(Context context) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open(ASSET), StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            return line == null || line.trim().isEmpty() ? UNKNOWN : line.trim();
        } catch (IOException e) {
            return UNKNOWN;
        }
    }
}
