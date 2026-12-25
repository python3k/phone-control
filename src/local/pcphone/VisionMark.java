package local.pcphone;

// One thing the vision overlay draws on a camera picture (0..1 of the picture): a text overlaid with its outlined
// translation (T1), an outline with a small label, or the status chip.
final class VisionMark {

    enum Kind { COVER, OUTLINE, CHIP }

    final Kind kind;
    final VisionBox box;
    final String text;
    final int dot;
    final boolean dashed;

    VisionMark(Kind kind, VisionBox box, String text) {
        this(kind, box, text, 0, false);
    }

    // dot: the chip's state colour (0 none); dashed: an outline while AR tracking is lost.
    VisionMark(Kind kind, VisionBox box, String text, int dot, boolean dashed) {
        this.kind = kind;
        this.box = box;
        this.text = text;
        this.dot = dot;
        this.dashed = dashed;
    }
}
