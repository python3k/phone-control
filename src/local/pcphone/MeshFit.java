package local.pcphone;

import android.content.Context;

import java.util.Locale;

// A 3D file's mesh made ready to draw as a figure (MeshRaster: +y up, facing -z): turned so its up axis is +y (most
// OBJ and PLY files are y-up; some scanners write z-up, pcphone config figure-file-up z) and its front, +z as in
// glTF (-y in z-up files), faces the camera at azimuth 0; then centred on its vertical axis, the lowest point at
// height 0 and scaled to height 1. The AR figure gets its height in metres from the placing, as other figures do.
final class MeshFit {

    static final String UP_KEY = "figure_file_up";

    enum Up {
        Y, Z;

        String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        // null when the text names no axis.
        static Up of(String text) {
            if (text == null) {
                return null;
            }
            for (Up up : values()) {
                if (up.code().equals(text.trim().toLowerCase(Locale.ROOT))) {
                    return up;
                }
            }
            return null;
        }
    }

    private MeshFit() {
    }

    static Up stored(Context context) {
        Up up = Up.of(context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).getString(UP_KEY, Up.Y.code()));
        return up == null ? Up.Y : up;
    }

    static void store(Context context, Up up) {
        context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putString(UP_KEY, up.code()).apply();
    }

    // A new mesh; the colours, triangles, texture coordinates and groups are shared with the given one.
    static Mesh fit(Mesh mesh, Up up) throws MeshFileException {
        float[] p = mesh.positions;
        float[] out = new float[p.length];
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < p.length; i += 3) {
            float x = -p[i];
            float y = up == Up.Z ? p[i + 2] : p[i + 1];
            float z = up == Up.Z ? p[i + 1] : -p[i + 2];
            out[i] = x;
            out[i + 1] = y;
            out[i + 2] = z;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        float tall = maxY - minY;
        if (!(tall > 0)) {
            throw new MeshFileException("The model has no height along " + up.code() + "; try pcphone config figure-file-up "
                + (up == Up.Y ? "z" : "y"));
        }
        float scale = 1 / tall;
        float centreX = (minX + maxX) / 2;
        float centreZ = (minZ + maxZ) / 2;
        for (int i = 0; i < out.length; i += 3) {
            out[i] = (out[i] - centreX) * scale;
            out[i + 1] = (out[i + 1] - minY) * scale;
            out[i + 2] = (out[i + 2] - centreZ) * scale;
        }
        return mesh.withPositions(out);
    }
}
