package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

// The animated GPU view's pure parts: reading skins, normals, morph targets and animations from a GLB (GlbReader,
// GlbRig, GlbClip), sampling (LINEAR, STEP, CUBICSPLINE, slerp), the skinning maths the vertex shader does
// (GlbRig.palette and skin), crossfades (NpcPlayer, NpcPose.blend), the built-in test motion, the packing for the chip
// (NpcGlMesh), the view matrix (NpcFrame), and source checks for the renderer, the view and the viewer's fallback.
public final class NpcAnimationCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/preview8/preview8_textured.glb");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        readsRig();
        sampling();
        skinning();
        crossfade();
        testMotion();
        packing();
        frame();
        sources();
        riley();
        rileySmile();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // Two joints (root, child one up), a skinned triangle with a morph target, a prop mesh on its own node, and one
    // animation with a LINEAR rotation, a STEP translation, a CUBICSPLINE translation and a weights channel.
    static byte[] riggedFile() {
        GlbCheck.Bin bin = new GlbCheck.Bin();
        bin.floats(0, 0, 0, 0, 2, 0, 1, 1, 0);
        bin.floats(0, 0, 1, 0, 0, 1, 0, 0, 1);
        bin.raw((byte) 0, (byte) 0, (byte) 0, (byte) 0, (byte) 1, (byte) 0, (byte) 0, (byte) 0, (byte) 0, (byte) 1, (byte) 0, (byte) 0);
        bin.floats(1, 0, 0, 0, 1, 0, 0, 0, 0.5f, 0.5f, 0, 0);
        bin.shorts(0, 1, 2).pad();
        bin.floats(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1);
        bin.floats(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, -1, 0, 1);
        bin.floats(0, 0, 0, 0, 0, 0, 0, 0, 1);
        bin.floats(0, 1);
        bin.floats(0, 0, 0, 1, 0, 0, 0.70710677f, 0.70710677f);
        bin.floats(0, 1, 0, 0, 3, 0);
        bin.floats(0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0);
        bin.floats(0, 1);
        int[][] views = {{0, 36}, {36, 36}, {72, 12}, {84, 48}, {132, 6}, {140, 128}, {268, 36}, {304, 8}, {312, 32}, {344, 24}, {368, 72}, {440, 8}};
        StringBuilder viewJson = new StringBuilder();
        for (int[] v : views) {
            viewJson.append(viewJson.length() == 0 ? "" : ",").append("{\"buffer\":0,\"byteOffset\":").append(v[0]).append(",\"byteLength\":").append(v[1]).append("}");
        }
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,2,3]}],"
            + "\"nodes\":[{\"name\":\"root\",\"children\":[1]},{\"name\":\"child\",\"translation\":[0,1,0]},"
            + "{\"name\":\"skinned\",\"mesh\":0,\"skin\":0,\"translation\":[9,9,9]},{\"name\":\"prop\",\"mesh\":1,\"translation\":[5,0,0]}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"JOINTS_0\":2,\"WEIGHTS_0\":3},\"indices\":4,"
            + "\"targets\":[{\"POSITION\":6}]}],\"weights\":[0.25],\"extras\":{\"targetNames\":[\"smile\"]}},"
            + "{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1},\"indices\":4}]}],"
            + "\"skins\":[{\"joints\":[0,1],\"inverseBindMatrices\":5}],"
            + "\"animations\":[{\"name\":\"wave\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"rotation\"}},"
            + "{\"sampler\":1,\"target\":{\"node\":1,\"path\":\"translation\"}},{\"sampler\":2,\"target\":{\"node\":0,\"path\":\"translation\"}},"
            + "{\"sampler\":3,\"target\":{\"node\":2,\"path\":\"weights\"}}],"
            + "\"samplers\":[{\"input\":7,\"output\":8},{\"input\":7,\"output\":9,\"interpolation\":\"STEP\"},"
            + "{\"input\":7,\"output\":10,\"interpolation\":\"CUBICSPLINE\"},{\"input\":7,\"output\":11}]}],"
            + "\"buffers\":[{\"byteLength\":" + bin.at() + "}],\"bufferViews\":[" + viewJson + "],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":1,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":2,\"componentType\":5121,\"count\":3,\"type\":\"VEC4\"},"
            + "{\"bufferView\":3,\"componentType\":5126,\"count\":3,\"type\":\"VEC4\"},"
            + "{\"bufferView\":4,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"},"
            + "{\"bufferView\":5,\"componentType\":5126,\"count\":2,\"type\":\"MAT4\"},"
            + "{\"bufferView\":6,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":7,\"componentType\":5126,\"count\":2,\"type\":\"SCALAR\"},"
            + "{\"bufferView\":8,\"componentType\":5126,\"count\":2,\"type\":\"VEC4\"},"
            + "{\"bufferView\":9,\"componentType\":5126,\"count\":2,\"type\":\"VEC3\"},"
            + "{\"bufferView\":10,\"componentType\":5126,\"count\":6,\"type\":\"VEC3\"},"
            + "{\"bufferView\":11,\"componentType\":5126,\"count\":2,\"type\":\"SCALAR\"}]}";
        return GlbCheck.glb(json, bin.bytes.toByteArray());
    }

    static GlbModel rigged() throws IOException {
        return GlbCheck.read(riggedFile());
    }

    private static void readsRig() throws IOException {
        GlbModel model = rigged();
        GlbRig rig = model.rig;
        expect("a rigged file has a rig", true, rig != null);
        expect("a still file has none", true, GlbCheck.read(GlbCheck.triangle("", "", "", "image/jpeg")).rig == null);
        expect("nodes with names", "[root, child, skinned, prop]", Arrays.toString(rig.names));
        expect("parents", "[-1, 0, -1, -1]", Arrays.toString(rig.parents));
        expect("two joints, then the prop's own entry", "2 3", rig.jointCount + " " + rig.paletteSize());
        expect("skinned vertices in bind space (its node's transform left out)", "[0.0, 2.0, 0.0]",
            Arrays.toString(Arrays.copyOfRange(model.mesh.positions, 3, 6)));
        expect("the prop in its rest world position", "[5.0, 2.0, 0.0]", Arrays.toString(Arrays.copyOfRange(model.mesh.positions, 12, 15)));
        expect("joints per vertex", "[0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 2, 0, 0, 0]",
            Arrays.toString(Arrays.copyOfRange(rig.vertexJoints, 0, 16)));
        expect("weights per vertex", "[0.5, 0.5, 0.0, 0.0, 1.0, 0.0]", Arrays.toString(Arrays.copyOfRange(rig.vertexWeights, 8, 14)));
        expect("normals read", "[0.0, 0.0, 1.0]", Arrays.toString(Arrays.copyOfRange(rig.normals, 0, 3)));
        expect("one morph named from extras.targetNames", "smile 0 3 0.25", rig.morphs.get(0).name + " " + rig.morphs.get(0).start + " "
            + rig.morphs.get(0).end + " " + rig.morphDefaults[0]);
        expect("the skinned node's weights map to its morph", "0 1", rig.nodeMorphStart[2] + " " + rig.nodeMorphCount[2]);
        expect("one clip with four channels", "wave 4 1.0", rig.clips.get(0).name() + " " + rig.clips.get(0).channels.size() + " "
            + rig.clips.get(0).duration());
        float[] palette = rig.palette(new NpcPose(rig), new float[rig.nodeCount() * 16], new float[rig.paletteSize() * 16]);
        double off = 0;
        for (int e = 0; e < rig.paletteSize(); e++) {
            for (int i = 0; i < 16; i++) {
                off = Math.max(off, Math.abs(palette[e * 16 + i] - (i % 5 == 0 ? 1 : 0)));
            }
        }
        expect("the rest palette is the identity (bind = rest)", true, off < 1e-6);
        expect("a file with animations is noted", true, model.motionIgnored);
    }

    private static void sampling() throws IOException {
        GlbClip clip = rigged().rig.clips.get(0);
        float[] out = new float[4];
        GlbClip.sample(clip.channels.get(0), 0.5f, out);
        expect("LINEAR rotation: slerp halfway is 45 degrees about z", "0.0000 0.0000 0.3827 0.9239", f4(out));
        GlbClip.sample(clip.channels.get(1), 0.5f, out);
        expect("STEP holds the earlier key", "0.000 1.000 0.000", f3(out));
        GlbClip.sample(clip.channels.get(1), 1f, out);
        expect("at the last key its value", "0.000 3.000 0.000", f3(out));
        GlbClip.sample(clip.channels.get(1), 7f, out);
        expect("after the last key the last value holds", "0.000 3.000 0.000", f3(out));
        GlbClip.sample(clip.channels.get(2), 0.5f, out);
        expect("CUBICSPLINE: Hermite with the out tangent of key 0 (2) and in tangent of key 1 (0)", "0.750 0.000 0.000", f3(out));
        GlbClip.sample(clip.channels.get(2), -1f, out);
        expect("before the first key the first value (not the tangent)", "0.000 0.000 0.000", f3(out));
        GlbClip.sample(clip.channels.get(3), 0.25f, out);
        expect("weights interpolate linearly", "0.250", String.format(Locale.ROOT, "%.3f", out[0]));
        expect("key search", "0 0 1 2", GlbClip.keyBefore(new float[] {0, 1, 2, 3}, 0f) + " " + GlbClip.keyBefore(new float[] {0, 1, 2, 3}, 0.99f)
            + " " + GlbClip.keyBefore(new float[] {0, 1, 2, 3}, 1f) + " " + GlbClip.keyBefore(new float[] {0, 1, 2, 3}, 2.5f));
        float[] q = new float[4];
        NpcPose.slerp(new float[] {0, 0, 0, 1}, 0, new float[] {0, 0, 0, -1}, 0, 0.5f, q, 0);
        expect("slerp takes the short way (q and -q are the same turn)", "0.0000 0.0000 0.0000 1.0000", f4(q));
        NpcPose pose = new NpcPose(rigged().rig);
        clip.pose(1, pose);
        expect("a clip poses its nodes", "0.000 3.000 0.000 / 1.000", f3(Arrays.copyOfRange(pose.t, 3, 6)) + " / "
            + String.format(Locale.ROOT, "%.3f", pose.weights[0]));
    }

    private static void skinning() throws IOException {
        GlbModel model = rigged();
        GlbRig rig = model.rig;
        NpcPose pose = new NpcPose(rig);
        pose.r[4 + 2] = 0.70710677f;
        pose.r[4 + 3] = 0.70710677f;
        pose.weights[0] = 0;
        float[] palette = rig.palette(pose, new float[rig.nodeCount() * 16], new float[rig.paletteSize() * 16]);
        expect("a vertex on the root does not move", "0.000 0.000 0.000", f3(rig.skin(palette, model.mesh.positions, 0, pose.weights)));
        expect("a vertex on the child turns 90 degrees about the child's head", "-1.000 1.000 0.000",
            f3(rig.skin(palette, model.mesh.positions, 1, pose.weights)));
        expect("half and half is the average of both", "0.500 1.500 0.000", f3(rig.skin(palette, model.mesh.positions, 2, pose.weights)));
        pose.weights[0] = 1;
        expect("the morph offset comes before the skinning", "0.500 1.500 1.000", f3(rig.skin(palette, model.mesh.positions, 2, pose.weights)));
        expect("the prop follows its own node only", "5.000 2.000 0.000", f3(rig.skin(palette, model.mesh.positions, 4, pose.weights)));
        NpcPose moved = new NpcPose(rig);
        moved.t[3 * 3] += 1;
        float[] propPalette = rig.palette(moved, new float[rig.nodeCount() * 16], new float[rig.paletteSize() * 16]);
        expect("a moved prop node carries its vertices", "6.000 2.000 0.000", f3(rig.skin(propPalette, model.mesh.positions, 4, null)));
        float[] inverse = GlbRig.invert(new float[] {2, 0, 0, 0, 0, 4, 0, 0, 0, 0, 1, 0, 3, 5, 7, 1}, 0);
        expect("inverse of scale and move", "0.500 0.250 1.000 -1.500 -1.250 -7.000", String.format(Locale.ROOT, "%.3f %.3f %.3f %.3f %.3f %.3f",
            inverse[0], inverse[5], inverse[10], inverse[12], inverse[13], inverse[14]));
        expect("parents first", "[2, 0, 1]", Arrays.toString(GlbRig.order(new int[] {2, 0, -1})));
        NpcPose turned = new NpcPose(rig);
        turned.turnInWorld(1, new double[] {0, 0, 1}, Math.PI / 2);
        expect("a turn in the world on a child of an unturned root", "0.0000 0.0000 0.7071 0.7071", f4(Arrays.copyOfRange(turned.r, 4, 8)));
    }

    // A motion that holds one node at a fixed translation.
    static NpcMotion holding(String name, float x) {
        return new NpcMotion() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public double duration() {
                return 2;
            }

            @Override
            public void pose(double seconds, NpcPose out) {
                out.t[0] = x;
            }
        };
    }

    private static void crossfade() throws IOException {
        GlbRig rig = rigged().rig;
        NpcPlayer player = new NpcPlayer(rig);
        player.play(holding("a", 0), true, 1, 0);
        player.step(0.1);
        expect("plain play", "0.000", String.format(Locale.ROOT, "%.3f", player.pose().t[0]));
        player.play(holding("b", 1), true, 1, 1);
        player.step(0.5);
        expect("halfway through the fade (smoothstep 0.5)", "0.500", String.format(Locale.ROOT, "%.3f", player.pose().t[0]));
        expect("the fade weight", "0.500", String.format(Locale.ROOT, "%.3f", player.fadeWeight()));
        player.step(0.25);
        float before = player.pose().t[0];
        player.play(holding("c", -1), true, 1, 1);
        player.step(0);
        expect("a new motion during a fade starts from the pose as it stands (no jump)", true, Math.abs(player.pose().t[0] - before) < 1e-6);
        player.step(1.5);
        expect("after the fade only the new motion", "-1.000 c", String.format(Locale.ROOT, "%.3f ", player.pose().t[0]) + player.playing());
        player.play(holding("d", 2), false, 2, 0);
        player.step(5);
        expect("held at its end when not looped, at its speed", "2.000", String.format(Locale.ROOT, "%.3f", player.time()));
        player.pause(true);
        player.step(1);
        expect("paused: the clock stands", "2.000 false", String.format(Locale.ROOT, "%.3f ", player.time()) + player.moving());
        player.pause(false);
        player.play(new GlbClipLoop(), true, 1, 0);
        player.step(2.5);
        expect("a loop wraps", "0.500", String.format(Locale.ROOT, "%.3f", player.time()));
        NpcPose a = new NpcPose(rig);
        NpcPose b = new NpcPose(rig);
        b.r[4 + 2] = 1;
        b.r[4 + 3] = 0;
        NpcPose out = new NpcPose(rig);
        NpcPose.blend(a, b, 0.5f, out);
        expect("blend turns halfway (90 of 180 degrees about z)", "0.0000 0.0000 0.7071 0.7071", f4(Arrays.copyOfRange(out.r, 4, 8)));
        int[] driven = new int[1];
        player.driver((pose, world) -> {
            driven[0]++;
            pose.weights[0] = world[1 * 16 + 13];
        });
        player.play(NpcMotion.REST, true, 1, 0);
        player.step(0.1);
        expect("the driver runs each step with the world matrices and sets weights", "1 1.000", driven[0] + String.format(Locale.ROOT, " %.3f", player.morphWeights()[0]));
    }

    private static final class GlbClipLoop implements NpcMotion {
        @Override
        public String name() {
            return "loop";
        }

        @Override
        public double duration() {
            return 1;
        }

        @Override
        public void pose(double seconds, NpcPose out) {
        }
    }

    // A small MakeHuman-like rig: root, head above it, right upper and lower arm hanging down on the figure's right.
    static GlbRig arms() {
        String[] names = {"root", "head", "upperarm01.R", "lowerarm01.R"};
        int[] parents = {-1, 0, 0, 2};
        float[] t = {0, 1, 0, 0, 0.5f, 0, -0.2f, 0.3f, 0, -0.15f, -0.25f, 0};
        float[] r = {0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1};
        float[] s = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
        float[] inverse = new float[64];
        for (int e = 0; e < 4; e++) {
            for (int i = 0; i < 16; i += 5) {
                inverse[e * 16 + i] = 1;
            }
        }
        return new GlbRig(names, parents, t, r, s, new float[4][], new int[] {0, 1, 2, 3}, inverse, null, 4, new short[4], new float[] {1, 0, 0, 0},
            null, Collections.<GlbRig.Morph>emptyList(), new float[0], new int[] {-1, -1, -1, -1}, new int[4], Collections.<GlbClip>emptyList());
    }

    private static void testMotion() {
        GlbRig rig = arms();
        NpcTestMotion motion = new NpcTestMotion(rig);
        expect("no smile morph in this rig", -1, motion.smile);
        expect("joints found by name", "1 2 3", motion.head + " " + motion.upperArm + " " + motion.lowerArm);
        NpcPose pose = new NpcPose(rig);
        motion.pose(0, pose);
        NpcPose rest = new NpcPose(rig);
        float diff = 0;
        for (int i = 0; i < pose.r.length; i++) {
            diff = Math.max(diff, Math.abs(pose.r[i] - rest.r[i]));
        }
        expect("at time 0 it is the rest pose (the loop joins without a jump)", true, diff < 1e-6);
        pose.rest();
        motion.pose(NpcTestMotion.PERIOD / 2, pose);
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        float elbowY = world[3 * 16 + 13];
        float shoulderY = world[2 * 16 + 13];
        expect("halfway the arm is up: the elbow above the shoulder", true, elbowY > shoulderY + 0.2f);
        expect("and out to the figure's right (-x), not across the body", true, world[3 * 16 + 12] < world[2 * 16 + 12]);
        pose.rest();
        motion.pose(NpcTestMotion.PERIOD / 4, pose);
        double[] head = pose.worldRotation(1);
        expect("a quarter in, the head has turned (about 35 degrees)", true, Math.abs(2 * Math.toDegrees(Math.acos(Math.min(1, Math.abs(head[3])))) - 35) < 2);
        expect("raise is 0 at both ends and 1 halfway", "0.000 1.000 0.000", String.format(Locale.ROOT, "%.3f %.3f %.3f",
            NpcTestMotion.raise(0), NpcTestMotion.raise(NpcTestMotion.PERIOD / 2), NpcTestMotion.raise(NpcTestMotion.PERIOD)));
        GlbRig bare = new GlbRig(new String[] {"a"}, new int[] {-1}, new float[3], new float[] {0, 0, 0, 1}, new float[] {1, 1, 1}, new float[1][],
            new int[] {0}, new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}, null, 1, new short[4], new float[] {1, 0, 0, 0}, null,
            Collections.<GlbRig.Morph>emptyList(), new float[0], new int[] {-1}, new int[1], Collections.<GlbClip>emptyList());
        NpcPose still = new NpcPose(bare);
        new NpcTestMotion(bare).pose(1, still);
        expect("a rig without the named joints stays still", "0.0 0.0 0.0 1.0", still.r[0] + " " + still.r[1] + " " + still.r[2] + " " + still.r[3]);
    }

    private static void packing() throws IOException {
        GlbModel model = rigged();
        NpcGlMesh mesh = NpcGlMesh.pack(model);
        expect("one vertex buffer of STRIDE bytes per vertex", 6 * NpcGlMesh.STRIDE, mesh.vertices.capacity());
        expect("offsets stay inside the stride and in order", true, NpcGlMesh.POSITION_OFFSET < NpcGlMesh.NORMAL_OFFSET
            && NpcGlMesh.NORMAL_OFFSET < NpcGlMesh.UV_OFFSET && NpcGlMesh.UV_OFFSET < NpcGlMesh.COLOUR_OFFSET
            && NpcGlMesh.COLOUR_OFFSET < NpcGlMesh.JOINTS_OFFSET && NpcGlMesh.JOINTS_OFFSET + 8 == NpcGlMesh.WEIGHTS_OFFSET
            && NpcGlMesh.WEIGHTS_OFFSET + 4 == NpcGlMesh.VERTEX_OFFSET && NpcGlMesh.VERTEX_OFFSET + 4 == NpcGlMesh.STRIDE);
        java.nio.ByteBuffer v = mesh.vertices;
        int third = 2 * NpcGlMesh.STRIDE;
        expect("joints as unsigned shorts", "0 1", v.getShort(third + NpcGlMesh.JOINTS_OFFSET) + " " + v.getShort(third + NpcGlMesh.JOINTS_OFFSET + 2));
        expect("weights as bytes summing to 255", "127 128", (v.get(third + NpcGlMesh.WEIGHTS_OFFSET) & 0xFF) + " " + (v.get(third + NpcGlMesh.WEIGHTS_OFFSET + 1) & 0xFF));
        expect("its own vertex number", 2, v.getInt(third + NpcGlMesh.VERTEX_OFFSET));
        expect("one index list per group, 32-bit", "1 6", mesh.groupIndices.length + " " + (mesh.groupIndices[0].capacity()));
        expect("one morph in the texture with its range", "1 [0, 3, 0] 1.0", mesh.morphCount + " " + Arrays.toString(mesh.morphRanges) + " " + mesh.morphTexels.get(2 * 4 + 2));
        int[] q = new int[4];
        NpcGlMesh.quantize(new float[] {1 / 3f, 1 / 3f, 1 / 3f, 0}, 0, q);
        expect("thirds still sum to 255", 255, q[0] + q[1] + q[2] + q[3]);
        expect("at least 12 morph targets reach the shader (pose correctives besides the smile)", true, NpcGlMesh.MAX_MORPHS >= 12);
    }

    private static void frame() throws IOException {
        float[] positions = {-1, 0, -0.5f, 1, 2, 0.5f, 0, 1, 0};
        NpcFrame.Fit fit = NpcFrame.fit(positions, MeshFit.Up.Y);
        float[] top = apply(fit.matrix, 1, 2, 0.5f);
        expect("the fit stands it up as MeshFit does (x and z mirrored, height 1, feet at 0)", "-0.500 1.000 -0.250", f3(top));
        Mesh fitted = MeshFit.fit(new Mesh(positions, new float[0], new int[] {0, 1, 2}), MeshFit.Up.Y);
        expect("the same as MeshFit.fit", f3(Arrays.copyOfRange(fitted.positions, 3, 6)), f3(top));
        expect("reach as MeshRaster's", "0.559", String.format(Locale.ROOT, "%.3f", fit.reach));
        float[] z = apply(NpcFrame.fit(new float[] {0, 0, 0, 0, 1, 3}, MeshFit.Up.Z).matrix, 0, 1, 3);
        expect("z-up files stand on z", "0.000 1.000 0.167", f3(z));
        NpcFrame.ModelTurnState view = new NpcFrame.ModelTurnState(30, 20, 1.5, 10, 12, -7);
        float[] m = NpcFrame.view(0.5, view, 1080, 2000);
        double[] want = NpcFrame.ndc(0.2, 0.7, -0.3, 0.5, view, 1080, 2000);
        float[] got = apply(m, 0.2f, 0.7f, -0.3f);
        expect("the matrix is the screen mapping", true, Math.abs(got[0] - want[0]) < 1e-5 && Math.abs(got[1] - want[1]) < 1e-5 && Math.abs(got[2] - want[2]) < 1e-5);
        NpcFrame.ModelTurnState straight = new NpcFrame.ModelTurnState(0, 0, 1, 0, 0, 0);
        double[] head = NpcFrame.screen(0, 1, 0, 0.25, straight, 1000, 2000);
        double[] feet = NpcFrame.screen(0, 0, 0, 0.25, straight, 1000, 2000);
        expect("at zoom 1 the figure fills the height, centred", "500 0 500 2000", String.format(Locale.ROOT, "%.0f %.0f %.0f %.0f", head[0], head[1], feet[0], feet[1]));
        double[] front = NpcFrame.screen(0, 0.5, -0.2, 0.25, straight, 1000, 2000);
        double[] back = NpcFrame.screen(0, 0.5, 0.2, 0.25, straight, 1000, 2000);
        expect("the front (fitted -z, MeshRaster's) is nearer at azimuth 0", true, front[2] > back[2]);
        double[] side = NpcFrame.screen(0.2, 0.5, 0, 0.25, straight, 1000, 2000);
        expect("fitted +x shows on the left (MeshRaster: x = -fitted x)", true, side[0] < 500);
        double[] zoomed = NpcFrame.screen(0, 1, 0, 0.25, new NpcFrame.ModelTurnState(0, 0, 2, 0, 0, 0), 1000, 2000);
        expect("zoom 2 doubles the distance from the centre", "-1000", String.format(Locale.ROOT, "%.0f", zoomed[1]));
        double[] banked = NpcFrame.screen(0, 1, 0, 0.25, new NpcFrame.ModelTurnState(0, 0, 1, 90, 0, 0), 1000, 2000);
        expect("a 90 degree bank turns the head clockwise to the right", "1500 1000", String.format(Locale.ROOT, "%.0f %.0f", banked[0], banked[1]));
        float[] shown = NpcFrame.shownSize(0.25, 0, 1000, 2000, 1);
        expect("shown size for keepInView", "1000 2000", String.format(Locale.ROOT, "%.0f %.0f", shown[0], shown[1]));
        float[] light = NpcFrame.lightTurn(straight);
        expect("light turn at azimuth 0: fitted -z faces the viewer", "1.0 -1.0", -light[0] + " " + light[8]);
    }

    private static void sources() throws IOException {
        String renderer = source("src/local/pcphone/NpcGlRenderer.java");
        String view = source("src/local/pcphone/NpcView.java");
        String viewer = source("src/local/pcphone/ModelViewer.java");
        expect("GLSL ES 3.00", true, NpcGlRenderer.VERTEX_SHADER.startsWith("#version 300 es\n") && NpcGlRenderer.FRAGMENT_SHADER.startsWith("#version 300 es\n"));
        expect("skinning in the vertex shader from the palette texture", true, NpcGlRenderer.VERTEX_SHADER.contains("texelFetch(u_palette")
            && NpcGlRenderer.VERTEX_SHADER.contains("a_weights.x * joint(a_joints.x)"));
        expect("morph offsets before skinning", true, NpcGlRenderer.VERTEX_SHADER.indexOf("texelFetch(u_morphs") < NpcGlRenderer.VERTEX_SHADER.indexOf("mat4 skin"));
        expect("MeshRaster's light", true, NpcGlRenderer.VERTEX_SHADER.contains(String.format(Locale.ROOT, "%.4f", MeshRaster.AMBIENT)));
        expect("the palette is a float texture (no uniform limit)", true, renderer.contains("GLES30.GL_RGBA32F"));
        expect("integer joints", true, renderer.contains("glVertexAttribIPointer(4, 4, GLES20.GL_UNSIGNED_SHORT"));
        expect("32-bit indices", true, renderer.contains("GLES20.GL_UNSIGNED_INT, 0)"));
        expect("an OpenGL ES 3 context", true, view.contains("setEGLContextClientVersion(3)"));
        expect("pinch zooms at the pinch point, two fingers pan", true, view.contains("turn.zoomAt(detector.getScaleFactor(), x, y") && view.contains("turn.panTo(x, y);"));
        expect("drag turns, two fingers bank, double tap does not zoom (it is the controls' reset)", true, view.contains("turn.drag(dx, dy")
            && view.contains("turn.twistTo(angle, x, y") && !view.contains("ModelTurn.DOUBLE_TAP_ZOOM") && view.contains("turn.reset();"));
        String controls = source("src/local/pcphone/NpcControls.java");
        expect("Reset button and double tap are two triggers of one reset", true, controls.contains("\"Reset\", this::reset)")
            && controls.contains("                } else {\n                    reset();\n                }\n                return true;"));
        expect("double tap in the air with Pose on: the view resets, not the pose", true, controls.contains("if (posing && inAir(event)) {\n                    if (look.airIsCamera) {\n                        host.resetView();"));
        expect("reset: the pose in Pose mode, the view in Camera mode", true, controls.contains("if (posing) {\n            command(\"reset\", RESET_POSE);")
            && controls.contains("host.resetView();"));
        expect("the button's description follows the mode", true, NpcControls.resetHint(true).startsWith("Reset pose")
            && NpcControls.resetHint(false).startsWith("Reset view"));
        expect("the view matrix from the turn state each frame", true, view.contains("NpcFrame.view(model.fit.reach, view, width, height)"));
        expect("continuous while moving, on demand otherwise", true, view.contains("setRenderMode(RENDERMODE_WHEN_DIRTY)") && view.contains("setRenderMode(RENDERMODE_CONTINUOUSLY)"));
        expect("fps in the log", true, view.contains("\"npc gpu fps=%.1f"));
        expect("a failure falls back to the processor's pictures", true, view.contains("main.post(fallback)") && viewer.contains("still.run()"));
        expect("the viewer picks the live view for a rigged GLB on an OpenGL ES 3 phone", true, viewer.contains("NpcView.supported(context)")
            && viewer.contains("NpcView.rigged(app, hash)"));
        expect("the viewer still draws its frames off the main thread", true, viewer.contains("worker.execute(") && viewer.contains("model.draw("));
        expect("the sniff reads only the JSON", true, source("src/local/pcphone/GlbReader.java").contains("static boolean moves(java.io.File file)"));
    }

    private static final Path RILEY_SMILE = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");

    private static void rileySmile() throws IOException {
        if (!Files.exists(RILEY_SMILE)) {
            System.out.println("skipped: no " + RILEY_SMILE);
            return;
        }
        byte[] bytes = Files.readAllBytes(RILEY_SMILE);
        GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb;
        GlbRig rig = model.rig;
        NpcTestMotion motion = new NpcTestMotion(rig);
        expect("Riley smile: 163 joints and a smile morph found", true, rig.jointCount == 163 && motion.smile >= 0);
        GlbRig.Morph smile = rig.morphs.get(motion.smile);
        NpcPose pose = new NpcPose(rig);
        motion.pose(NpcTestMotion.PERIOD / 2, pose);
        expect("Riley smile: the test motion smiles fully halfway", "1.000", String.format(Locale.ROOT, "%.3f", pose.weights[motion.smile]));
        double biggest = 0;
        for (float d : smile.deltas) {
            biggest = Math.max(biggest, Math.abs(d));
        }
        System.out.println(String.format(Locale.ROOT, "Riley smile: morph %s vertices %d..%d default %.2f largest offset %.4f, %d vertices",
            smile.name, smile.start, smile.end, rig.morphDefaults[motion.smile], biggest, model.mesh.vertexCount()));
        expect("Riley smile: the morph moves something", true, biggest > 1e-4);
    }

    private static void riley() throws IOException {
        if (!Files.exists(RILEY)) {
            System.out.println("skipped: no " + RILEY);
            return;
        }
        long started = System.nanoTime();
        byte[] bytes = Files.readAllBytes(RILEY);
        GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb;
        GlbRig rig = model.rig;
        expect("Riley: 163 joints, all meshes skinned", "163 163", rig.jointCount + " " + rig.paletteSize());
        expect("Riley: normals read", true, rig.normals != null);
        float[] palette = rig.palette(new NpcPose(rig), new float[rig.nodeCount() * 16], new float[rig.paletteSize() * 16]);
        double worst = 0;
        for (int v = 0; v < model.mesh.vertexCount(); v += 97) {
            float[] p = rig.skin(palette, model.mesh.positions, v, null);
            for (int c = 0; c < 3; c++) {
                worst = Math.max(worst, Math.abs(p[c] - model.mesh.positions[v * 3 + c]));
            }
        }
        expect("Riley: the rest pose skins onto itself", true, worst < 1e-4);
        NpcTestMotion motion = new NpcTestMotion(rig);
        expect("Riley: test motion finds head and right arm", true, motion.head >= 0 && motion.upperArm >= 0 && motion.lowerArm >= 0);
        NpcPlayer player = new NpcPlayer(rig);
        player.play(motion, true, 1, 0);
        long stepStart = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            player.step(1 / 30.0);
        }
        double stepMs = (System.nanoTime() - stepStart) / 1e6 / 100;
        NpcGlMesh mesh = NpcGlMesh.pack(model);
        System.out.println(String.format(Locale.ROOT, "Riley: vertices %d, palette %d, step %.3f ms, packed %.1f MB, read+pack %d ms",
            model.mesh.vertexCount(), rig.paletteSize(), stepMs, mesh.bytes() / 1048576.0, (System.nanoTime() - started) / 1000000));
        expect("Riley: a player step is well under a frame", true, stepMs < 5);
    }

    private static float[] apply(float[] m, float x, float y, float z) {
        return new float[] {m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]};
    }

    private static String f3(float[] v) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", v[0] + 0f, v[1] + 0f, v[2] + 0f);
    }

    private static String f4(float[] v) {
        return String.format(Locale.ROOT, "%.4f %.4f %.4f %.4f", v[0] + 0f, v[1] + 0f, v[2] + 0f, v[3] + 0f);
    }

    private static String source(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
