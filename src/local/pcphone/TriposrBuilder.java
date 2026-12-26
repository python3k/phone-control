package local.pcphone;

import android.graphics.Bitmap;

import java.io.IOException;
import java.util.List;

// The FigureBuilder behind pcphone config figure-builder triposr: one picture, the one nearest the front, is cut out
// and handed to the TripoSR build (NpcMeshes, in its own process); the other pictures are not used by this model.
final class TriposrBuilder implements FigureBuilder {

    private final NpcCutout cutout;
    private final MeshPlan plan;

    TriposrBuilder(NpcCutout cutout) {
        this(cutout, MeshPlan.PICTURES_ONLY);
    }

    TriposrBuilder(NpcCutout cutout, MeshPlan plan) {
        this.cutout = cutout;
        this.plan = plan;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        List<AngledPicture> pictures = input.pictures;
        int front = FigureBuilders.frontIndex(pictures);
        if (front < 0) {
            throw new IOException("no picture");
        }
        Bitmap cut = ViewSetBuilder.cutOut(cutout, pictures.get(front).source.open());
        cutout.release();
        if (cut == null) {
            throw new IOException("no subject found in the front picture");
        }
        return NpcMeshes.shared.buildNow(id, cut, progress, plan);
    }
}
