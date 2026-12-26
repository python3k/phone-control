package local.pcphone;

import android.graphics.Bitmap;

import java.util.Map;
import java.util.WeakHashMap;

// The contact shadow under one placed figure, as both drawing paths need it: a mask shaped like the figure's contact
// band (made once per picture and style), on the floor plane through its anchor, seen through this frame's camera;
// null while shadows are off.
final class NpcShadow {

    private static final Map<Bitmap, NpcGround.ShadowMask> masks = new WeakHashMap<>();

    private NpcShadow() {
    }

    static NpcGround.ProjectedShadow under(long id, Bitmap picture, float[] anchor, double heightM, float[] pose, ArCameraModel model, int turn) {
        String style = NpcGroundSettings.shadow;
        if (NpcGround.SHADOW_OFF.equals(style) || picture == null || picture.getHeight() <= 0) {
            return null;
        }
        NpcGround.Contact contact = NpcFeet.of(id, picture);
        double widthM = heightM * picture.getWidth() / picture.getHeight();
        NpcGround.ShadowMask mask = maskFor(picture, contact, style, NpcGroundSettings.debug);
        NpcGround.Shadow shadow = NpcGround.shadowOnGround(anchor, ArMath.translation(pose), heightM, widthM, contact, NpcGroundSettings.feetTrim, mask);
        return NpcGround.project(shadow, pose, model, turn, NpcGround.SHADOW_CELLS);
    }

    private static NpcGround.ShadowMask maskFor(Bitmap picture, NpcGround.Contact contact, String style, boolean debug) {
        synchronized (masks) {
            NpcGround.ShadowMask mask = masks.get(picture);
            if (mask != null && mask.style.equals(style) && mask.debug == debug) {
                return mask;
            }
        }
        NpcGround.ShadowMask made = NpcGround.shadowMask(contact, style, debug);
        synchronized (masks) {
            masks.put(picture, made);
        }
        return made;
    }
}
