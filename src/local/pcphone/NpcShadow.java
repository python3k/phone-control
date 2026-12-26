package local.pcphone;

import android.graphics.Bitmap;

// The contact shadow under one placed figure, as both drawing paths need it: as wide as the figure's real feet in its
// picture, on the floor plane through its feet point, seen through this frame's camera; null while shadows are off.
final class NpcShadow {

    private NpcShadow() {
    }

    static NpcGround.ProjectedShadow under(long id, Bitmap picture, float[] feet, double heightM, float[] pose, ArCameraModel model, int turn) {
        if (NpcGround.SHADOW_OFF.equals(NpcGroundSettings.shadow) || picture == null || picture.getHeight() <= 0) {
            return null;
        }
        NpcGround.Foot foot = NpcFeet.of(id, picture);
        double widthM = heightM * picture.getWidth() / picture.getHeight();
        double acrossM = foot.acrossShare(!NpcGroundSettings.feetTrim) * widthM;
        NpcGround.Shadow shadow = NpcGround.shadowOnGround(feet, ArMath.translation(pose), heightM, foot.widthShare * widthM, acrossM);
        return NpcGround.project(shadow, pose, model, turn, NpcGround.SHADOW_CELLS);
    }
}
