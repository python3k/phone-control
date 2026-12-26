package local.pcphone;

import android.graphics.Bitmap;

import java.util.Map;
import java.util.WeakHashMap;

// Each cut-out's contact with the floor (NpcGround.contactOf), found once per picture and kept while the picture
// lives; from it the feet trim: the figure's bottom centre, lifted a touch, stands on the anchor. Any thread.
final class NpcFeet {

    static final double[] NO_SHIFT = {0, 0};

    private static final Map<Bitmap, NpcGround.Contact> known = new WeakHashMap<>();

    private NpcFeet() {
    }

    static NpcGround.Contact of(long id, Bitmap picture) {
        if (picture == null || picture.isRecycled()) {
            return NpcGround.Contact.NONE;
        }
        NpcGround.Contact contact = known(picture);
        if (contact != null) {
            return contact;
        }
        NpcGround.Contact found = NpcGround.contactOf(rows(picture));
        synchronized (known) {
            known.put(picture, found);
        }
        AppLog.info(NpcGround.contactText(id, found));
        return found;
    }

    // The contact already found for this picture; null before it was measured.
    static NpcGround.Contact known(Bitmap picture) {
        synchronized (known) {
            return known.get(picture);
        }
    }

    // How far the picture moves so the figure's bottom centre stands on the anchor: {down share of its height, across
    // share of its width}; none while the feet trim is off. Measures the picture either way, so its contact is logged.
    static double[] shift(long id, Bitmap picture) {
        NpcGround.Contact contact = of(id, picture);
        if (!NpcGroundSettings.feetTrim) {
            return NO_SHIFT;
        }
        return new double[] {contact.downShare(true), contact.acrossShare(true)};
    }

    // The same shift for a rectangle of another width (toWidthPerHeight) on the same feet and head: down is a share of
    // the height and stays, across is a share of the width and is scaled so it moves the same distance.
    static double[] inWidth(double[] shift, double fromWidthPerHeight, double toWidthPerHeight) {
        if (shift == null || toWidthPerHeight <= 0) {
            return NO_SHIFT;
        }
        return new double[] {shift[0], shift[1] * fromWidthPerHeight / toWidthPerHeight};
    }

    static String offsetText(long id, NpcGround.Contact contact) {
        return "offset " + (contact.marginPx + contact.liftPx()) + " px for id=" + id;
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
