package local.pcphone;

// Motions one joint brings about in its neighbours while the AI or the user moves it (user, 2026-12-31), for drags,
// poses and reach, never for clips:
//  - the knee follows the hip (the hamstring rule's automatic part): when the hip is pulled past what the knee's bend
//    allows (NpcLimits.kneeNeeded), the knee bends just enough first, within its own range, so the hip can go on up to
//    its cap; a locked knee does not bend (then the hip stops at the rule, as before);
//  - curling up: past CURL_FROM_DEG of hip flexion the lower spine (the spine below the chest, NpcBodyFit.chestStart)
//    rounds forward by CURL_GAIN degrees per degree beyond, within the spine's limits, so the thigh can come to the
//    belly and chest (the pelvis tilting back, as far as the rig's spine carries it).
// Both are "at least" rules (they add only what is missing), so running them again on the same pose changes nothing.
// The bones they turned are kept in touched until cleared, for a drag to hold them. By role (NpcRoles); glTF's +y up
// and +z front. Plain Java, no Android types.
final class NpcCouplings {

    static final double CURL_FROM_DEG = 110;
    static final double CURL_GAIN = 3;

    private final GlbRig rig;
    private final NpcLimits limits;
    private final int[] hips;
    private final int[] lumbar;
    private final int pelvis;
    private final int lumbarTop;
    private final double[] pelvisRest;
    private final double[] lumbarRestDirection;
    final boolean[] touched;

    NpcCouplings(GlbRig rig, NpcLimits limits) {
        this.rig = rig;
        this.limits = limits;
        this.touched = new boolean[rig.nodeCount()];
        NpcRoles roles = NpcRoles.of(rig);
        NpcPose rest = new NpcPose(rig);
        float[] world = rig.worlds(rest, new float[rig.nodeCount() * 16]);
        hips = roles.humanoid() ? new int[] {roles.thigh[0], roles.thigh[1]} : new int[0];
        if (roles.humanoid()) {
            int top = NpcBodyFit.chestStart(roles, world);
            int count = 0;
            while (count < roles.spine.length && roles.spine[count] != top) {
                count++;
            }
            lumbar = java.util.Arrays.copyOf(roles.spine, count);
            pelvis = roles.hips;
            lumbarTop = top;
            pelvisRest = rest.worldRotation(pelvis);
            lumbarRestDirection = NpcTestMotion.unit(NpcPose.rotate(NpcPose.conjugate(pelvisRest),
                NpcIk.minus(NpcIk.position(world, top), NpcIk.position(world, roles.spine[0]))));
        } else {
            lumbar = new int[0];
            pelvis = -1;
            lumbarTop = -1;
            pelvisRest = null;
            lumbarRestDirection = null;
        }
    }

    void clearTouched() {
        java.util.Arrays.fill(touched, false);
    }

    private boolean hip(int node) {
        for (int h : hips) {
            if (h == node && limits.kneeOf(h) >= 0) {
                return true;
            }
        }
        return false;
    }

    // Before a hip is held within its limits: its knee bends as far as the hamstring rule needs for where the hip is
    // pulled now (unless the knee is locked).
    void beforeClamp(NpcPose pose, int node, boolean[] locked) {
        if (!hip(node)) {
            return;
        }
        int knee = limits.kneeOf(node);
        if (locked != null && locked[knee]) {
            return;
        }
        double short_ = limits.kneeNeeded(node, limits.hipFlexion(pose, node)) - limits.kneeFlexion(pose, node);
        if (short_ > NpcLimits.TOLERANCE_DEG) {
            limits.bendKnee(pose, node, short_);
            touched[knee] = true;
        }
    }

    // After a hip is held within its limits: the lower spine rounds as far as the hip's flexion beyond CURL_FROM_DEG
    // asks, the unlocked bones each their share.
    void afterClamp(NpcPose pose, int node, boolean[] locked) {
        if (!hip(node) || lumbar.length == 0 || lumbarRestDirection == null) {
            return;
        }
        double flexion = limits.hipFlexion(pose, node);
        double wanted = (flexion - CURL_FROM_DEG) * CURL_GAIN;
        if (!(wanted > 0)) {
            return;
        }
        double short_ = wanted - lumbarFlexion(pose);
        if (short_ <= NpcLimits.TOLERANCE_DEG) {
            return;
        }
        int free = 0;
        for (int n : lumbar) {
            free += (locked == null || !locked[n]) && !limits.fixed(n) ? 1 : 0;
        }
        if (free == 0) {
            return;
        }
        // The pelvis's side axis now (its rest +x carried by its turn): turning about it by a positive angle brings +y to +z.
        double[] side = NpcPose.rotate(NpcPose.multiply(pose.worldRotation(pelvis), NpcPose.conjugate(pelvisRest)), new double[] {1, 0, 0});
        for (int n : lumbar) {
            if ((locked != null && locked[n]) || limits.fixed(n)) {
                continue;
            }
            pose.turnInWorld(n, side, Math.toRadians(short_ / free));
            limits.clamp(pose, n);
            touched[n] = true;
        }
    }

    // How far the lower spine is bent forward from its rest (degrees), seen from the pelvis.
    double lumbarFlexion(NpcPose pose) {
        float[] world = new float[rig.nodeCount() * 16];
        rig.worldsAlong(pose, lumbarTop, world);
        double[] d = NpcIk.minus(NpcIk.position(world, lumbarTop), NpcIk.position(world, lumbar[0]));
        // In the pelvis's frame, then shown as if the pelvis stood at rest.
        double[] inPelvis = NpcPose.rotate(NpcPose.conjugate(pose.worldRotation(pelvis)), d);
        double[] now = NpcPose.rotate(pelvisRest, inPelvis);
        double[] then = NpcPose.rotate(pelvisRest, lumbarRestDirection);
        return Math.toDegrees(Math.atan2(now[2], now[1]) - Math.atan2(then[2], then[1]));
    }
}
