package local.pcphone;

import android.graphics.Bitmap;

import java.util.Map;
import java.util.WeakHashMap;

// Each cut-out's real feet (NpcGround.footOf), found once per picture from its bottom rows up and kept while the
// picture lives. Any thread.
final class NpcFeet {

    private static final Map<Bitmap, NpcGround.Foot> known = new WeakHashMap<>();

    private NpcFeet() {
    }

    static NpcGround.Foot of(long id, Bitmap picture) {
        if (picture == null || picture.isRecycled()) {
            return NpcGround.Foot.NONE;
        }
        synchronized (known) {
            NpcGround.Foot foot = known.get(picture);
            if (foot != null) {
                return foot;
            }
        }
        NpcGround.Foot found = NpcGround.footOf(rows(picture));
        synchronized (known) {
            known.put(picture, found);
        }
        AppLog.info("npc ground feet-trim=" + NpcGround.onOff(NpcGroundSettings.feetTrim) + " (" + offsetText(id, found) + ")");
        return found;
    }

    static String offsetText(long id, NpcGround.Foot foot) {
        return "offset " + foot.marginPx + " px for id=" + id;
    }

    private static NpcGround.AlphaRows rows(Bitmap picture) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        int[] pixels = new int[width];
        return new NpcGround.AlphaRows() {
            @Override
            public int width() {
                return width;
            }

            @Override
            public int height() {
                return height;
            }

            @Override
            public void row(int y, int[] into) {
                picture.getPixels(pixels, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    into[x] = pixels[x] >>> 24;
                }
            }
        };
    }
}
