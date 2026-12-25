package local.pcphone;

// One entry of the vision queue. The picture itself is kept by the app next to the queue, under the same id; pose is
// null for a translate item, and forgotten when the orientation sensor restarts its reference.
final class VisionItem {

    final long id;
    final VisionKind kind;
    CapturePose pose;
    ArCapture ar;
    final long queuedAtMs;
    int offers;
    long deadlineMs;

    VisionItem(long id, VisionKind kind, CapturePose pose, long queuedAtMs) {
        this.id = id;
        this.kind = kind;
        this.pose = pose;
        this.queuedAtMs = queuedAtMs;
    }
}
