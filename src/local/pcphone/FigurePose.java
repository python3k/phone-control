package local.pcphone;

// Everything the user can adjust on one placed figure: where its feet stand (the world point its anchor was made at,
// the direction it faced then and whether that point was guessed), its height, lean, own turn and mirror flag. One
// undo step of the figure edits (FigureEdits) is one such pose. Two poses are the same when every value is; the feet
// count as the same only when they are the same array, as every placement makes a new one (a new anchor).
final class FigurePose {

    final float[] feet;
    final double frontAzimuth;
    final boolean guessed;
    final double heightM;
    final double leanDegrees;
    final double turnDegrees;
    final boolean turned;
    final boolean mirrored;

    FigurePose(float[] feet, double frontAzimuth, boolean guessed, double heightM, double leanDegrees, double turnDegrees,
               boolean turned, boolean mirrored) {
        this.feet = feet;
        this.frontAzimuth = frontAzimuth;
        this.guessed = guessed;
        this.heightM = heightM;
        this.leanDegrees = leanDegrees;
        this.turnDegrees = turnDegrees;
        this.turned = turned;
        this.mirrored = mirrored;
    }

    boolean sameAs(FigurePose other) {
        return other != null && feet == other.feet && frontAzimuth == other.frontAzimuth && guessed == other.guessed
            && heightM == other.heightM && leanDegrees == other.leanDegrees && turnDegrees == other.turnDegrees
            && turned == other.turned && mirrored == other.mirrored;
    }
}
