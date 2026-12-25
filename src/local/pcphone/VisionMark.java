package local.pcphone;

// One thing the vision overlay draws on a camera picture (0..1 of the picture): a text covered by a dark box with its
// translation (T1), an outline with a small label, or the status chip.
final class VisionMark {

    enum Kind { COVER, OUTLINE, CHIP }

    final Kind kind;
    final VisionBox box;
    final String text;

    VisionMark(Kind kind, VisionBox box, String text) {
        this.kind = kind;
        this.box = box;
        this.text = text;
    }
}
