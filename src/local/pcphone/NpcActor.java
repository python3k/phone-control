package local.pcphone;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

// One rigged NPC ready to animate, whatever view draws it (the full-screen viewer, NpcView, or a placed figure in the
// AR camera view, ArGlRenderer): the GLB (GlbModel with its rig), its packing for the graphics chip (NpcGlMesh), its
// framing (NpcFrame.Fit: glTF to the figure frame, MeshFit's height 1, feet at 0, centred, front -z, the frame a placed
// figure's FigureMesh has), the motion ring (its clips, the built-in test motion, the rest pose) and the animator that
// owns its state, with the kept joint limits, corrective drivers and saved poses (NpcAnimCommand.prepare) and the
// body's capsules (NpcBodyFit). Made on a worker; from then on only the thread that draws it steps the animator.
final class NpcActor {

    final GlbModel model;
    final NpcGlMesh mesh;
    final NpcFrame.Fit fit;
    final List<NpcMotion> motions;
    final NpcAnimator animator;
    // The model's key (its file's SHA-256), for saved poses and the state.
    final String key;
    // The figure frame (+x its left, +y up, +z its front, 1 = its height) to glTF, for the animator's positions.
    final float[] figureToGlb;
    final long bodyFitMs;

    private NpcActor(GlbModel model, NpcGlMesh mesh, NpcFrame.Fit fit, List<NpcMotion> motions, NpcAnimator animator, String key, long bodyFitMs) {
        this.model = model;
        this.mesh = mesh;
        this.fit = fit;
        this.motions = motions;
        this.animator = animator;
        this.key = key;
        this.figureToGlb = NpcView.figureToGlb(fit.matrix);
        this.bodyFitMs = bodyFitMs;
    }

    // With the app's kept rig data (its role map first) and saved poses for this key (NpcAnimCommand) and the stored up axis.
    static NpcActor load(Context app, GlbModel model, String key) throws MeshFileException {
        if (model != null && model.rig != null) {
            NpcAnimCommand.mapRoles(app, key, model.rig);
        }
        return of(model, MeshFit.stored(app), key, animator -> NpcAnimCommand.prepare(app, key, animator));
    }

    // What to give the fresh animator before it runs (limits, correctives, saved poses); may do nothing.
    interface Prepare {
        void prepare(NpcAnimator fresh);
    }

    static NpcActor of(GlbModel model, MeshFit.Up up, String key, Prepare prepare) throws MeshFileException {
        if (model == null || model.rig == null) {
            throw new MeshFileException("not a rigged GLB");
        }
        NpcFrame.Fit fit = NpcFrame.fit(model.mesh.positions, up);
        NpcGlMesh mesh = NpcGlMesh.pack(model);
        List<NpcMotion> motions = new ArrayList<>(model.rig.clips);
        motions.add(new NpcTestMotion(model.rig));
        motions.add(NpcMotion.REST);
        NpcAnimator animator = new NpcAnimator(model.rig, motions);
        prepare.prepare(animator);
        long bodyStarted = System.nanoTime();
        NpcBody body = NpcBodyFit.fit(model.rig, model.mesh);
        animator.body(body);
        return new NpcActor(model, mesh, fit, motions, animator, key, (System.nanoTime() - bodyStarted) / 1_000_000);
    }

    GlbRig rig() {
        return model.rig;
    }

    // The bones' world matrices (glTF) of the pose shown now, for the controls' frame (NpcScreen). On the stepping thread.
    float[] worlds() {
        return model.rig.worlds(animator.shown(), new float[model.rig.nodeCount() * 16]);
    }
}
