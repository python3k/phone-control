package local.pcphone;

import android.app.AlertDialog;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class Licenses {

    private static final String PREFIX = "license-";
    private static final String[] NAMES = {
        "PC Phone (Apache 2.0)",
        "whisper.cpp and ggml, speech engine (MIT)",
        "OpenAI Whisper, speech models (MIT)",
        "Silero VAD, speech detector (MIT)",
        "LLVM libc++, C++ library (Apache 2.0 with LLVM exceptions)",
        "Google Play Services for AR (ARCore), ARCore Additional Terms",
        "ONNX Runtime, on-device model runtime (MIT)",
        "U2-Net, cut-out model (Apache 2.0; ONNX conversion by rembg, MIT)",
        "TripoSR, 3D figure model, read from the phone's storage (MIT)"
    };
    private static final String[] FILES = {"pc-phone.txt", "whisper.cpp.txt", "openai-whisper.txt", "silero-vad.txt", "llvm-libcxx.txt", "arcore.txt", "onnxruntime.txt", "u2net.txt", "triposr.txt"};

    private Licenses() {
    }

    static void showList(Context context) {
        new AlertDialog.Builder(context)
            .setTitle("Licenses")
            .setItems(NAMES, (dialog, which) -> showText(context, which))
            .setNegativeButton("Close", null)
            .show();
    }

    private static void showText(Context context, int which) {
        new AlertDialog.Builder(context)
            .setTitle(NAMES[which])
            .setMessage(textOf(context, FILES[which]))
            .setPositiveButton("Back", (dialog, button) -> showList(context))
            .show();
    }

    private static String textOf(Context context, String file) {
        try (InputStream input = context.getAssets().open(PREFIX + file)) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read = input.read(chunk);
            while (read != -1) {
                text.write(chunk, 0, read);
                read = input.read(chunk);
            }
            return text.toString("UTF-8");
        } catch (IOException e) {
            AppLog.info("license text missing: " + file);
            return "This license text could not be read: " + file;
        }
    }
}
