package local.pcphone;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class BundledAsset {

    private BundledAsset() {
    }

    static File extractOnce(Context context, String assetName) throws IOException {
        AssetManager assets = context.getAssets();
        long assetLength;
        try (AssetFileDescriptor descriptor = assets.openFd(assetName)) {
            assetLength = descriptor.getLength();
        }
        File target = new File(context.getFilesDir(), assetName);
        if (target.isFile() && target.length() == assetLength) {
            return target;
        }
        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot create " + parent);
        }
        File partial = new File(parent, target.getName() + ".partial");
        try (InputStream input = assets.open(assetName); FileOutputStream output = new FileOutputStream(partial)) {
            byte[] chunk = new byte[1024 * 1024];
            int read = input.read(chunk);
            while (read != -1) {
                output.write(chunk, 0, read);
                read = input.read(chunk);
            }
        }
        if (!partial.renameTo(target)) {
            throw new IOException("cannot move " + partial + " to " + target);
        }
        return target;
    }
}
