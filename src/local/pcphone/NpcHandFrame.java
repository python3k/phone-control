package local.pcphone;

// One hand's directions in the rest pose, in glTF's world: along the hand (wrist to the middle finger), towards the
// thumb, and out of the palm; and per finger joint (NpcRoles.fingers: thumb, index, middle, ring, little; three each)
// the bone's direction and the axis it curls about towards the palm (a turn by a positive angle curls it in), plus the
// spread axis of each finger's first joint (positive: away from the middle finger; the thumb's: out of the palm). For
// the generic profile's hand rows (NpcGenericProfile) and the hand poses (NpcHandPoses). One job: the hand's rest
// geometry. Plain Java.
final class NpcHandFrame {

    final double[] along;
    final double[] thumbSide;
    final double[] palm;
    // [finger][joint]: the bone's direction and its curl axis (null where the rig lacks the bone).
    final double[][][] direction = new double[5][3][];
    final double[][][] curl = new double[5][3][];
    // [finger]: the first joint's spread axis (null for the middle finger and missing bones).
    final double[][] spread = new double[5][];

    NpcHandFrame(NpcRoles roles, NpcRestFrame frame, int s) {
        int hand = roles.hand[s];
        int[][] fingers = roles.fingers[s];
        double[] lateral = frame.lateral(s);
        double[] down = NpcRestFrame.scale(frame.up, -1);
        int middle = first(fingers[2], fingers[1], fingers[3]);
        double[] h = middle >= 0 ? frame.direction(hand, middle) : null;
        if (h == null) {
            h = frame.direction(roles.forearm[s], hand);
        }
        if (h == null) {
            h = down;
        }
        double[] thumb = fingers[1][0] >= 0 && fingers[4][0] >= 0 ? frame.direction(fingers[4][0], fingers[1][0]) : null;
        if (thumb == null) {
            thumb = frame.front;
        }
        thumb = NpcTestMotion.unit(NpcIk.minus(thumb, NpcRestFrame.scale(h, NpcIk.dot(thumb, h))));
        if (thumb == null) {
            thumb = frame.front;
        }
        double[] out = NpcRestFrame.scale(NpcTestMotion.cross(h, thumb), s == NpcRoles.LEFT ? 1 : -1);
        if (NpcIk.dot(out, lateral) > 0.9) {
            out = NpcRestFrame.scale(lateral, -1);
        }
        along = h;
        thumbSide = thumb;
        palm = out;
        for (int f = 0; f < 5; f++) {
            int[] bones = fingers[f];
            double[] previous = h;
            for (int p = 0; p < 3; p++) {
                int n = bones[p];
                if (n < 0) {
                    break;
                }
                double[] d = p + 1 < 3 && bones[p + 1] >= 0 ? frame.direction(n, bones[p + 1]) : null;
                if (d == null) {
                    d = previous;
                }
                previous = d;
                direction[f][p] = d;
                double[] towards = f == 0 ? NpcTestMotion.unit(NpcIk.minus(palm, thumbSide)) : palm;
                curl[f][p] = cross(d, f == 0 && p == 0 ? NpcRestFrame.scale(thumbSide, -1) : towards);
                if (p == 0 && f == 0) {
                    spread[f] = cross(d, palm);
                } else if (p == 0 && f != 2) {
                    spread[f] = cross(d, f == 1 ? thumbSide : NpcRestFrame.scale(thumbSide, -1));
                }
            }
        }
    }

    // The unit axis a bone pointing along d turns about to move its tip towards m (null when they are parallel).
    static double[] cross(double[] d, double[] m) {
        return NpcTestMotion.unit(NpcTestMotion.cross(d, m));
    }

    private static int first(int[]... bones) {
        for (int[] b : bones) {
            if (b.length > 0 && b[0] >= 0) {
                return b[0];
            }
        }
        return -1;
    }
}
