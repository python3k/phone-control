package local.pcphone;

// What a mesh-based figure builder keeps besides its pictures: the mesh itself, for the live 3D drawing on the graphics
// chip (npc-mesh-live on), and whether the pictures all around wait until something needs them (the live drawing is
// expected: npc-mesh-live and ar-gpu both on), so only the front view is drawn at once.
final class MeshPlan {

    static final MeshPlan PICTURES_ONLY = new MeshPlan(false, false);

    final boolean keepMesh;
    final boolean viewsLater;

    private MeshPlan(boolean keepMesh, boolean viewsLater) {
        this.keepMesh = keepMesh;
        this.viewsLater = viewsLater;
    }

    static MeshPlan of(boolean liveSwitch, boolean gpuSwitch) {
        return new MeshPlan(liveSwitch, liveSwitch && gpuSwitch);
    }

    String describe() {
        return viewsLater ? "mesh, views later" : keepMesh ? "mesh and views" : "views";
    }
}
