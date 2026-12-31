package local.pcphone;

// The floor as a limit (user, 2026-12-31): no body part below the figure frame's y = 0 while the AI or the user poses the
// body. The body's capsules (NpcBody; their ends minus their radius) or, without a fitted body, the joints count; how far
// the lowest lies below the floor is what the root must rise. A target on the floor (a contact) is raised by the part's
// radius, so the part touches the floor instead of sinking into it (soft contact: touching is allowed, going through
// not). Clips are trusted: the animator asks this only while free-pose layers act. One job: the floor's numbers.
// Plain Java.
final class NpcFloor {

    // Below this much (glTF units per figure height) nothing is lifted: touching the floor.
    static final double TOUCH = 0.002;

    boolean on = true;
    // How far the body's lowest point lies below the floor in the rest pose (glTF units, 0 when none): the floor counts
    // from there, so a model whose capsules dip a little below its feet at rest does not rise.
    private double restDepth;

    // The rest pose's own depth below the floor, measured once the body and the figure frame are known.
    void rest(GlbRig rig, NpcBody body, NpcFigureAxes axes, int[] joints) {
        restDepth = 0;
        restDepth = depth(rig, rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]), body,
            new double[body == null ? 0 : body.capsules.size() * 6], joints, axes);
    }

    // How far (glTF units) the lowest part lies below the floor now, 0 when nothing does.
    double depth(GlbRig rig, float[] world, NpcBody body, double[] ends, int[] joints, NpcFigureAxes axes) {
        double lowest = Double.MAX_VALUE;
        if (body != null && !body.empty()) {
            body.place(world, ends);
            for (int i = 0; i < body.capsules.size(); i++) {
                double r = body.capsules.get(i).radius;
                lowest = Math.min(lowest, axes.height(new double[] {ends[i * 6], ends[i * 6 + 1], ends[i * 6 + 2]}) - r);
                lowest = Math.min(lowest, axes.height(new double[] {ends[i * 6 + 3], ends[i * 6 + 4], ends[i * 6 + 5]}) - r);
            }
        } else {
            for (int n : joints) {
                if (n >= 0) {
                    lowest = Math.min(lowest, axes.height(NpcIk.position(world, n)));
                }
            }
        }
        double touch = TOUCH * axes.scale + restDepth;
        return lowest == Double.MAX_VALUE || lowest > -touch ? 0 : -lowest - restDepth;
    }

    // How far a lowest point (its height above the floor, glTF units) lies below where the floor lets it be; negative:
    // how far above.
    double below(double low, NpcFigureAxes axes) {
        return -restDepth - low;
    }

    // A target point raised so a part of this radius (glTF units) at it lies on or above the floor.
    double[] raise(double[] target, double radius, NpcFigureAxes axes) {
        if (!on) {
            return target;
        }
        double h = axes.height(target);
        if (h >= radius) {
            return target;
        }
        double up = radius - h;
        return new double[] {target[0] + axes.y[0] * up, target[1] + axes.y[1] * up, target[2] + axes.y[2] * up};
    }
}
