package local.pcphone;

// How far bones may stay beyond their joint limits for now, so that nothing snaps (user, 2026-12-31). When a grab,
// pose, reach or look-at takes over a bone that is already outside its limits (a clip may hold it there), the bone
// keeps that excess but may not go further out: per bone the degrees beyond its swing limit, below its twist range and
// above it, and beyond a joint rule that couples two motions (a locked bone: its turn from rest, as the swing), as
// found at that start. Each allowance only shrinks, as the bone comes back in, until the next start sets it again from
// the pose of that moment. NpcLimits measures and applies them; NpcCollisions keeps one per capsule pair the same way
// (its overlap, as the swing). This only holds the numbers. Plain Java, no Android types.
final class NpcSoftBounds {

    static final int SWING = 0;
    static final int TWIST_LOW = 1;
    static final int TWIST_HIGH = 2;
    // Degrees beyond a joint rule that couples two motions (the shoulder's cross-body rule).
    static final int RULE = 3;
    private static final int KINDS = 4;

    private final double[] allowed;

    NpcSoftBounds(int nodes) {
        allowed = new double[nodes * KINDS];
    }

    // Degrees the bone may be beyond its limits that way now (0: none).
    double allowed(int node, int kind) {
        return allowed[node * KINDS + kind];
    }

    // A start: the bone may stay as far out as it is now (degrees beyond, each 0 when within).
    void start(int node, double swing, double twistLow, double twistHigh) {
        allowed[node * KINDS + SWING] = Math.max(0, swing);
        allowed[node * KINDS + TWIST_LOW] = Math.max(0, twistLow);
        allowed[node * KINDS + TWIST_HIGH] = Math.max(0, twistHigh);
    }

    // A start for the joint rule: the bone may stay as far beyond it as it is now.
    void startRule(int node, double beyond) {
        allowed[node * KINDS + RULE] = Math.max(0, beyond);
    }

    // The bone is now this far out that way (already held to its allowance): the allowance shrinks to it, never grows.
    void settle(int node, int kind, double now) {
        int i = node * KINDS + kind;
        allowed[i] = Math.min(allowed[i], Math.max(0, now));
    }
}
