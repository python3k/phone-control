package local.pcphone;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Live 3D meshes on the graphics chip: the mesh is framed as MeshRaster frames its pictures, the model matrix stands
// it where the flat sprite stands (anchor, height, lean, feet trim) and turns its front to the camera of the placing as
// the views do, the projection is the CPU image's camera model through the turn and the pane's fit, the occlusion
// coordinates match the sprites', meshes split into 16-bit parts, the views wait until something needs them, and the
// switches, status and GL wiring are in place.
public final class MeshLiveCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        framingMatchesRaster();
        projectionMatchesCameraModel();
        modelMatchesSprite();
        yawMatchesViews();
        leanAndFeetTrim();
        depthRangeHoldsTheFigure();
        occlusionCoordinates();
        splitting();
        packing();
        lazyViews();
        settingsAndPlan();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // An uneven shape away from the origin, larger than 1, with a long arm along +x and a nose towards -z.
    private static Mesh shape() {
        float[] p = {
            2, 5, 3, 2.6f, 5, 3.4f, 1.6f, 5, 3.4f,
            2, 8, 3, 3.5f, 7, 3, 2, 7, 2.2f
        };
        int[] t = {0, 1, 2, 0, 1, 3, 1, 2, 3, 2, 0, 3, 3, 4, 1, 3, 5, 1, 0, 5, 3};
        return new Mesh(p, new float[0], t);
    }

    private static void framingMatchesRaster() {
        Mesh mesh = shape();
        FigureMesh live = FigureMesh.of(mesh, true, null);
        float[] p = live.mesh.positions;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < p.length; i += 3) {
            minX = Math.min(minX, p[i]);
            maxX = Math.max(maxX, p[i]);
            minY = Math.min(minY, p[i + 1]);
            maxY = Math.max(maxY, p[i + 1]);
            minZ = Math.min(minZ, p[i + 2]);
            maxZ = Math.max(maxZ, p[i + 2]);
        }
        near("framed: feet at 0", 0, minY, 1e-6);
        near("framed: height 1", 1, maxY, 1e-6);
        near("framed: axis through the box's middle (x)", 0, (minX + maxX) / 2, 1e-6);
        near("framed: axis through the box's middle (z)", 0, (minZ + maxZ) / 2, 1e-6);
        expect("framed: grey for every vertex without colours", p.length, live.mesh.colours.length);
        near("framed: MeshRaster's grey", MeshRaster.GREY, live.mesh.colours[4], 1e-6);
        expect("framed: no height, nothing kept", null, FigureMesh.of(new Mesh(new float[] {0, 1, 0, 1, 1, 0, 0, 1, 1}, new float[0], new int[] {0, 1, 2}), true, null));
        int height = 240;
        MeshRaster raster = new MeshRaster(mesh);
        int width = raster.widthFor(height);
        near("framed: reach as MeshRaster's width", width, Math.round(height * 2 * live.reach), 0.5);
        for (double angle : new double[] {0, 90, 200}) {
            MeshRaster.Picture picture = raster.draw(angle, 0, height, width);
            int[] opaque = opaqueBox(picture);
            double turn = Math.toRadians(angle);
            double left = Double.MAX_VALUE;
            double right = -Double.MAX_VALUE;
            double top = Double.MAX_VALUE;
            for (int i = 0; i < p.length; i += 3) {
                double across = -p[i] * Math.cos(turn) + p[i + 2] * Math.sin(turn);
                double x = (across + live.reach) * height;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, (1 - p[i + 1]) * height);
            }
            near("framed: left edge as MeshRaster draws it at " + angle, left, opaque[0], 1.5);
            near("framed: right edge as MeshRaster draws it at " + angle, right, opaque[2], 1.5);
            near("framed: top as MeshRaster draws it at " + angle, top, opaque[1], 1.5);
            near("framed: feet on the bottom row at " + angle, height, opaque[3], 1.5);
        }
        for (int marker : new int[] {4, 5}) {
            float[] colours = new float[p.length];
            java.util.Arrays.fill(colours, 0.5f);
            colours[marker * 3] = 1;
            colours[marker * 3 + 1] = 0;
            colours[marker * 3 + 2] = 0;
            MeshRaster marked = new MeshRaster(mesh.withColours(colours), false);
            for (double angle : new double[] {0, 90, 160, 200, 300}) {
                double turn = Math.toRadians(angle);
                double across = -p[marker * 3] * Math.cos(turn) + p[marker * 3 + 2] * Math.sin(turn);
                if (Math.abs(across) < 0.15) {
                    continue;
                }
                MeshRaster.Picture picture = marked.draw(angle, 0, height, width);
                double weight = 0;
                double sum = 0;
                for (int y = 0; y < picture.height; y++) {
                    for (int x = 0; x < picture.width; x++) {
                        int argb = picture.argb[y * picture.width + x];
                        double red = Math.max(0, ((argb >> 16) & 0xFF) - ((argb >> 8) & 0xFF)) * ((argb >>> 24) / 255.0);
                        weight += red;
                        sum += red * (x + 0.5);
                    }
                }
                expect("framed: vertex " + marker + "'s side at " + angle + " as MeshRaster draws it (not mirrored)", true,
                    Math.signum(sum / weight - width / 2.0) == Math.signum(across));
            }
        }
    }

    // left, top, right, bottom (right and bottom exclusive) of the pixels with any alpha.
    private static int[] opaqueBox(MeshRaster.Picture picture) {
        int[] box = {picture.width, picture.height, 0, 0};
        for (int y = 0; y < picture.height; y++) {
            for (int x = 0; x < picture.width; x++) {
                if ((picture.argb[y * picture.width + x] >>> 24) > 0) {
                    box[0] = Math.min(box[0], x);
                    box[1] = Math.min(box[1], y);
                    box[2] = Math.max(box[2], x + 1);
                    box[3] = Math.max(box[3], y + 1);
                }
            }
        }
        return box;
    }

    private static final ArCameraModel CAMERA = new ArCameraModel(0.78, 1.04, 0.49, 0.51, 640, 480);

    // A camera at eye, looking at target, world up kept up (ARCore pose, column-major).
    private static float[] lookAt(double[] eye, double[] target) {
        double[] f = unit(new double[] {target[0] - eye[0], target[1] - eye[1], target[2] - eye[2]});
        double[] r = unit(new double[] {-f[2], 0, f[0]});
        double[] u = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
        return new float[] {
            (float) r[0], (float) r[1], (float) r[2], 0,
            (float) u[0], (float) u[1], (float) u[2], 0,
            (float) -f[0], (float) -f[1], (float) -f[2], 0,
            (float) eye[0], (float) eye[1], (float) eye[2], 1
        };
    }

    private static double[] unit(double[] v) {
        double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[] {v[0] / length, v[1] / length, v[2] / length};
    }

    private static float[] rolled(float[] pose, double degrees) {
        double a = Math.toRadians(degrees);
        float[] out = pose.clone();
        for (int row = 0; row < 3; row++) {
            double x = pose[row];
            double y = pose[4 + row];
            out[row] = (float) (x * Math.cos(a) + y * Math.sin(a));
            out[4 + row] = (float) (-x * Math.sin(a) + y * Math.cos(a));
        }
        return out;
    }

    // Surface pixels (y down) of a point through a projection and a camera-space position.
    private static double[] pixels(float[] mvp, double x, double y, double z, int width, int height) {
        double[] clip = MeshLive.apply(mvp, x, y, z);
        return new double[] {(clip[0] / clip[3] + 1) / 2 * width, (1 - clip[1] / clip[3]) / 2 * height, clip[3], clip[2] / clip[3]};
    }

    private static void projectionMatchesCameraModel() {
        int width = 1080;
        int height = 2000;
        float[][] steadies = {null, {0.02f, -0.01f, 1.19f}};
        for (int turn : new int[] {0, 90, 180, 270}) {
            int[] size = GlGeometry.uprightSize(640, 480, turn);
            for (float[] steady : steadies) {
                PictureFit fit = PictureFit.shown(width, height, 0, size[0], size[1], new float[] {0.05f, 0, 0.95f, 1}, 1.5f, steady);
                float[] projection = MeshLive.projection(CAMERA, turn, fit, width, height, 0.1, 20);
                float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
                float[] pose = lookAt(new double[] {0, 0, 0}, new double[] {0, 0, -1});
                double worst = 0;
                double[][] points = {{0.3, -0.2, -2}, {-1.1, 0.7, -3.5}, {0.05, 0.4, -0.8}, {2, -1.5, -6}};
                for (double[] point : points) {
                    double[] gpu = pixels(MeshLive.multiply(projection, identity), point[0], point[1], point[2], width, height);
                    double[] sensor = ArMath.project(new float[] {(float) point[0], (float) point[1], (float) point[2]}, CAMERA, pose);
                    double[] upright = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
                    worst = Math.max(worst, Math.hypot(gpu[0] - fit.x((float) upright[0]), gpu[1] - fit.y((float) upright[1])));
                    near("projection: w is the optical-axis depth", -point[2], gpu[2], 1e-4);
                }
                near("projection: the camera model's pixel, turn " + turn + (steady == null ? "" : " steadied"), 0, worst, 0.02);
                near("projection: near plane at -1", -1, pixels(projection, 0, 0, -0.1, width, height)[3], 1e-4);
                near("projection: far plane at +1", 1, pixels(projection, 0, 0, -20, width, height)[3], 1e-3);
            }
        }
    }

    private static final int SURFACE_W = 1080;
    private static final int SURFACE_H = 2160;
    private static final int TURN = 90;

    private static PictureFit fit() {
        int[] size = GlGeometry.uprightSize(640, 480, TURN);
        return PictureFit.shown(SURFACE_W, SURFACE_H, 0, size[0], size[1], new float[] {0, 0, 1, 1}, 1f);
    }

    // The full model-view-projection for a figure.
    private static float[] mvp(float[] pose, float[] model) {
        float[] projection = MeshLive.projection(CAMERA, TURN, fit(), SURFACE_W, SURFACE_H, 0.05, 50);
        return MeshLive.multiply(projection, MeshLive.multiply(MeshLive.viewMatrix(pose), model));
    }

    // As mvp, with the picture unturned (turn 0), so the camera's right is the surface's right.
    private static float[] mvpUnturned(float[] pose, float[] model) {
        PictureFit whole = PictureFit.shown(SURFACE_W, SURFACE_H, 0, 640, 480, new float[] {0, 0, 1, 1}, 1f);
        float[] projection = MeshLive.projection(CAMERA, 0, whole, SURFACE_W, SURFACE_H, 0.05, 50);
        return MeshLive.multiply(projection, MeshLive.multiply(MeshLive.viewMatrix(pose), model));
    }

    private static void modelMatchesSprite() {
        float[] feet = {0.4f, -1.3f, -3.1f};
        double heightM = 1.7;
        float[] pose = rolled(lookAt(new double[] {0.1, 0.2, 0.4}, new double[] {0.35, -0.9, -3}), 8);
        PictureFit fit = fit();
        NpcMath.Billboard billboard = NpcMath.billboard(feet, heightM, pose, CAMERA, TURN);
        float[] model = MeshLive.modelMatrix(feet, heightM, MeshLive.yawDegrees(37), 0, NpcFeet.NO_SHIFT, 0.4, pose);
        float[] all = mvp(pose, model);
        double[] base = pixels(all, 0, 0, 0, SURFACE_W, SURFACE_H);
        double[] top = pixels(all, 0, 1, 0, SURFACE_W, SURFACE_H);
        near("model: feet on the sprite's feet (x)", fit.x((float) billboard.feetX), base[0], 0.05);
        near("model: feet on the sprite's feet (y)", fit.y((float) billboard.feetY), base[1], 0.05);
        near("model: head where the sprite's height ends (x)", fit.x((float) billboard.headX), top[0], 0.05);
        near("model: head where the sprite's height ends (y)", fit.y((float) billboard.headY), top[1], 0.05);
        near("model: feet depth as the sprite's", ArOcclusion.cameraDepthM(feet, pose), base[2], 1e-4);
        float[] head = {feet[0], (float) (feet[1] + heightM), feet[2]};
        near("model: head depth as the sprite's", ArOcclusion.cameraDepthM(head, pose), top[2], 1e-4);
        float[] sprite = ArGlRenderer.spriteOnSurface(billboard, 0.4, 0, fit);
        double spriteHeight = Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]);
        near("model: as tall on screen as the sprite", spriteHeight, Math.hypot(top[0] - base[0], top[1] - base[1]), 0.05);
        float[] scaled = MeshLive.modelMatrix(feet, 0.85, MeshLive.yawDegrees(37), 0, NpcFeet.NO_SHIFT, 0.4, pose);
        double[] half = pixels(mvp(pose, scaled), 0, 1, 0, SURFACE_W, SURFACE_H);
        double[] middle = pixels(all, 0, 0.5, 0, SURFACE_W, SURFACE_H);
        near("model: half the height is half the figure (pinch)", middle[0], half[0], 0.05);
        near("model: half the height is half the figure (pinch, y)", middle[1], half[1], 0.05);
    }

    private static void yawMatchesViews() {
        float[] feet = {1, 0, -2};
        double front = 30;
        for (double viewAngle : new double[] {0, 90, 200, 315}) {
            double azimuth = Math.toRadians(front + viewAngle);
            double[] eye = {feet[0] + 3 * Math.sin(azimuth), 0.8, feet[2] + 3 * Math.cos(azimuth)};
            float[] pose = lookAt(eye, new double[] {feet[0], 0.8, feet[2]});
            near("yaw: camera azimuth as NpcMath sees it", (front + viewAngle) % 360,
                NpcMath.azimuthDegrees(feet, new float[] {(float) eye[0], (float) eye[1], (float) eye[2]}), 1e-3);
            float[] all = mvpUnturned(pose, MeshLive.modelMatrix(feet, 1.6, MeshLive.yawDegrees(front), 0, NpcFeet.NO_SHIFT, 0.4, pose));
            double turn = Math.toRadians(viewAngle);
            double[] towardCamera = {-Math.sin(turn), 0, -Math.cos(turn)};
            double[] rightInView = {-Math.cos(turn), 0, Math.sin(turn)};
            double[] near = pixels(all, 0.3 * towardCamera[0], 0.5, 0.3 * towardCamera[2], SURFACE_W, SURFACE_H);
            double[] far = pixels(all, -0.3 * towardCamera[0], 0.5, -0.3 * towardCamera[2], SURFACE_W, SURFACE_H);
            expect("yaw: the side view " + viewAngle + " shows faces the camera", true, near[2] < far[2] - 0.5);
            double[] right = pixels(all, 0.3 * rightInView[0], 0.5, 0.3 * rightInView[2], SURFACE_W, SURFACE_H);
            double[] left = pixels(all, -0.3 * rightInView[0], 0.5, -0.3 * rightInView[2], SURFACE_W, SURFACE_H);
            expect("yaw: what view " + viewAngle + " shows on the right is on the right", true, right[0] > left[0] + 10);
        }
        float[] pose = lookAt(new double[] {0, 1, 3}, new double[] {0, 0.8, 0});
        float[] all = mvpUnturned(pose, MeshLive.modelMatrix(new float[] {0, 0, 0}, 1.6, MeshLive.yawDegrees(NpcMath.azimuthDegrees(new float[] {0, 0, 0},
            new float[] {0, 1, 3})), 0, NpcFeet.NO_SHIFT, 0.4, pose));
        expect("yaw: placed, its front (-z) faces the camera", true,
            pixels(all, 0, 0.5, -0.3, SURFACE_W, SURFACE_H)[2] < pixels(all, 0, 0.5, 0.3, SURFACE_W, SURFACE_H)[2]);
        expect("yaw: placed, its -x on the right, as MeshRaster's angle 0", true,
            pixels(all, -0.3, 0.5, 0, SURFACE_W, SURFACE_H)[0] > pixels(all, 0.3, 0.5, 0, SURFACE_W, SURFACE_H)[0]);
    }

    private static void leanAndFeetTrim() {
        float[] feet = {0.05f, -1.2f, -3};
        double heightM = 1.7;
        float[] pose = lookAt(new double[] {0, 0, 0}, new double[] {0.05, -0.35, -3});
        PictureFit fit = fit();
        NpcMath.Billboard billboard = NpcMath.billboard(feet, heightM, pose, CAMERA, TURN);
        for (double lean : new double[] {20, -35}) {
            float[] all = mvp(pose, MeshLive.modelMatrix(feet, heightM, 0, lean, NpcFeet.NO_SHIFT, 0.4, pose));
            double[] base = pixels(all, 0, 0, 0, SURFACE_W, SURFACE_H);
            double[] top = pixels(all, 0, 1, 0, SURFACE_W, SURFACE_H);
            float[] sprite = ArGlRenderer.spriteOnSurface(billboard, 0.4, lean, fit);
            double topX = (sprite[4] + sprite[6]) / 2;
            double topY = (sprite[5] + sprite[7]) / 2;
            double tall = Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]);
            near("lean " + lean + ": feet stay on the anchor (x)", fit.x((float) billboard.feetX), base[0], 0.05);
            near("lean " + lean + ": feet stay on the anchor (y)", fit.y((float) billboard.feetY), base[1], 0.05);
            near("lean " + lean + ": the head goes where the leaned sprite's top goes", 0, Math.hypot(top[0] - topX, top[1] - topY) / tall, 0.03);
            double turned = Math.toDegrees(Math.atan2(top[0] - base[0], -(top[1] - base[1])));
            double sprites = Math.toDegrees(Math.atan2(topX - base[0], -(topY - base[1])));
            near("lean " + lean + ": turned clockwise on screen as the sprite", sprites, turned, 1.5);
        }
        double[] shift = {0.03, 0.1};
        float[] all = mvp(pose, MeshLive.modelMatrix(feet, heightM, 0, 0, shift, 0.4, pose));
        double[] base = pixels(all, 0, 0, 0, SURFACE_W, SURFACE_H);
        float[] sprite = ArGlRenderer.spriteOnSurface(billboard, 0.4, 0, shift, fit);
        double tall = Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]);
        near("feet trim: the mesh's feet go where the sprite's bottom centre goes", 0,
            Math.hypot(base[0] - (sprite[0] + sprite[2]) / 2, base[1] - (sprite[1] + sprite[3]) / 2) / tall, 0.01);
    }

    private static void depthRangeHoldsTheFigure() {
        Mesh cube = new Mesh(new float[] {-1, 0, -1, 1, 0, -1, 1, 2, -1, -1, 2, -1, -1, 0, 1, 1, 0, 1, 1, 2, 1, -1, 2, 1},
            new float[0], new int[] {0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7});
        FigureMesh live = FigureMesh.of(cube, true, null);
        float[] feet = {0, -1, -2.5f};
        float[] pose = lookAt(new double[] {0, 0.3, 0}, new double[] {0, -0.5, -2.5});
        double[] shift = {0.02, 0.05};
        boolean inside = true;
        for (double lean : new double[] {0, 40, -80}) {
            for (double yaw : new double[] {0, 45, 170}) {
                float[] model = MeshLive.modelMatrix(feet, 1.8, yaw, lean, shift, 0.9, pose);
                double[] range = MeshLive.depthRange(ArOcclusion.cameraDepthM(feet, pose), 1.8, live.reach, shift, 0.9);
                float[] modelView = MeshLive.multiply(MeshLive.viewMatrix(pose), model);
                float[] p = live.mesh.positions;
                for (int i = 0; i < p.length; i += 3) {
                    double depth = -MeshLive.apply(modelView, p[i], p[i + 1], p[i + 2])[2];
                    inside &= depth > range[0] && depth < range[1];
                }
            }
        }
        expect("depth range: every corner, any lean and turn, between near and far", true, inside);
        double[] close = MeshLive.depthRange(0.3, 1.8, 0.5, null, 1);
        near("depth range: never nearer than the near limit", MeshLive.NEAR_M, close[0], 1e-9);
    }

    private static void occlusionCoordinates() {
        PictureFit fit = PictureFit.shown(SURFACE_W, SURFACE_H, 0, 480, 640, new float[] {0.1f, 0, 0.9f, 1}, 1.3f, new float[] {0.01f, 0.02f, 1.19f});
        ArDepthCrop crop = ArDepthCrop.fromImageCornersInTexture(new float[] {0, 0.125f, 1, 0.125f, 0, 0.875f, 1, 0.875f});
        float[] rows = MeshLive.depthRows(fit, TURN, crop, SURFACE_H);
        double worst = 0;
        for (float[] at : new float[][] {{10.5f, 20.5f}, {540.5f, 1080.5f}, {1000.5f, 2100.5f}}) {
            float[] sprite = ArOcclusion.depthUv(new float[] {at[0], SURFACE_H - at[1]}, fit, TURN, crop);
            double u = rows[0] * at[0] + rows[1] * at[1] + rows[2];
            double v = rows[3] * at[0] + rows[4] * at[1] + rows[5];
            worst = Math.max(worst, Math.hypot(u - sprite[0], v - sprite[1]));
        }
        near("occlusion: a fragment's depth coordinates are the sprites'", 0, worst, 1e-3);
    }

    private static void splitting() {
        int side = 40;
        float[] positions = new float[side * side * 3];
        List<Integer> list = new ArrayList<>();
        for (int y = 0; y + 1 < side; y++) {
            for (int x = 0; x + 1 < side; x++) {
                int a = y * side + x;
                list.add(a);
                list.add(a + 1);
                list.add(a + side);
                list.add(a + 1);
                list.add(a + side + 1);
                list.add(a + side);
            }
        }
        int[] triangles = new int[list.size()];
        for (int i = 0; i < triangles.length; i++) {
            triangles[i] = list.get(i);
        }
        List<MeshChunks.Chunk> one = MeshChunks.split(triangles, positions.length / 3, MeshChunks.MAX_VERTICES);
        expect("split: a small mesh is one part", 1, one.size());
        expect("split: one part keeps every vertex", side * side, one.get(0).vertices.length);
        List<MeshChunks.Chunk> parts = MeshChunks.split(triangles, positions.length / 3, 100);
        expect("split: several parts", true, parts.size() > 16);
        boolean small = true;
        boolean inRange = true;
        List<Integer> back = new ArrayList<>();
        for (MeshChunks.Chunk part : parts) {
            small &= part.vertices.length <= 100;
            for (int index : part.indices) {
                inRange &= index >= 0 && index < part.vertices.length;
                back.add(part.vertices[index]);
            }
        }
        expect("split: no part over the limit", true, small);
        expect("split: indices inside their part", true, inRange);
        expect("split: every triangle kept, in order", list, back);
        expect("split: the 16-bit limit", 65535, MeshChunks.MAX_VERTICES);
        int[] repeated = {0, 0, 1, 1, 2, 3};
        List<MeshChunks.Chunk> tight = MeshChunks.split(repeated, 4, 3);
        expect("split: a corner repeated in a triangle counts once", 2, tight.size());
        expect("split: bytes counted", (long) side * side * MeshChunks.STRIDE + 2L * triangles.length, MeshChunks.bytes(one));
        expect("split: an empty mesh is no part", 0, MeshChunks.split(new int[0], 0, 100).size());
    }

    private static void packing() {
        MeshChunks.Chunk chunk = new MeshChunks.Chunk(new int[] {2, 0}, new int[] {0, 1, 0});
        float[] positions = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        float[] colours = {0, 0, 0, 0, 0, 0, 1, 0.5f, 2};
        float[] normals = {0, 0, 0, 0, 0, 0, 0, -1, 1};
        MeshChunks.Packed packed = MeshChunks.pack(chunk, positions, colours, normals);
        ByteBuffer v = packed.vertices.duplicate().order(ByteOrder.nativeOrder());
        expect("pack: stride per vertex", 2 * MeshChunks.STRIDE, v.remaining());
        near("pack: position of the part's first vertex (the mesh's third)", 7, v.getFloat(MeshChunks.POSITION_OFFSET), 1e-6);
        expect("pack: colour as bytes, cut to 0..1", "255,128,255,255", (v.get(12) & 0xFF) + "," + (v.get(13) & 0xFF) + "," + (v.get(14) & 0xFF) + "," + (v.get(15) & 0xFF));
        expect("pack: normal as signed bytes", "0,-127,127", v.get(16) + "," + v.get(17) + "," + v.get(18));
        near("pack: second vertex", 1, v.getFloat(MeshChunks.STRIDE), 1e-6);
        expect("pack: index count", 3, packed.indexCount);
        expect("pack: indices as shorts", 1, (int) packed.indices.duplicate().order(ByteOrder.nativeOrder()).getShort(2));
        Mesh mesh = shape();
        FigureMesh live = FigureMesh.of(mesh, false, null);
        live.prepare();
        List<MeshChunks.Packed> first = live.takePacked();
        List<MeshChunks.Packed> again = live.takePacked();
        expect("pack: prepared parts handed out once", true, first != again && first.size() == again.size());
        expect("pack: bytes of the parts", (long) mesh.vertexCount() * MeshChunks.STRIDE + 2L * mesh.triangles.length, FigureMesh.bytes(first));
    }

    private static void lazyViews() throws InterruptedException {
        NpcFigure.log = line -> { };
        AtomicInteger runs = new AtomicInteger();
        NpcFigure.View front = new NpcFigure.View(0, null);
        NpcFigure figure = new NpcFigure(7, Collections.singletonList(front), null, () -> {
            runs.incrementAndGet();
            List<NpcFigure.View> all = new ArrayList<>();
            all.add(front);
            for (int i = 1; i < 24; i++) {
                all.add(new NpcFigure.View(i * 15, null));
            }
            return all;
        }, 24);
        expect("later: the front only at first", 1, figure.views().size());
        expect("later: counted with the views to come", 24, figure.viewCount());
        expect("later: pending", true, figure.viewsPending());
        NpcFigure.Blend first = figure.blend(100, 0);
        expect("later: until then the front stands for every side", front, first.first);
        for (int wait = 0; wait < 200 && figure.viewsPending(); wait++) {
            Thread.sleep(10);
        }
        expect("later: drawn once asked", 24, figure.views().size());
        expect("later: no longer pending", false, figure.viewsPending());
        near("later: then the side views show", 105, figure.blend(100, 0).first.angleDegrees, 1e-9);
        figure.needViews();
        Thread.sleep(50);
        expect("later: drawn only once", 1, runs.get());
        NpcFigure failing = new NpcFigure(8, Collections.singletonList(front), null, () -> {
            throw new IllegalStateException("no memory");
        }, 24);
        failing.facing(90);
        Thread.sleep(100);
        expect("later: a failure keeps the front", 1, failing.views().size());
        NpcFigure plain = new NpcFigure(9, Collections.singletonList(front));
        expect("plain: complete at once", false, plain.viewsPending());
        expect("plain: no mesh", null, plain.mesh);
        expect("mode: a picture", "2d", plain.mode(false));
        expect("mode: views", "views", figure.mode(false));
        NpcFigure meshed = new NpcFigure(10, Collections.singletonList(front), FigureMesh.of(shape(), true, null));
        expect("mode: a mesh drawn live", "mesh", meshed.mode(true));
        expect("mode: a mesh shown as pictures", "mesh-kept", meshed.mode(false));
        NpcFigure.Blend still = NpcFigure.still(null);
        expect("still: one picture, not blended", false, still.blended());
    }

    private static void settingsAndPlan() {
        expect("switch: live", NpcMeshSettings.LIVE_KEY, NpcMeshSettings.keyOf("npc-mesh-live"));
        expect("switch: shade", NpcMeshSettings.SHADE_KEY, NpcMeshSettings.keyOf("npc-mesh-shade"));
        expect("switch: others are not these", null, NpcMeshSettings.keyOf("npc-shadow"));
        expect("switch: live on by default", true, NpcMeshSettings.LIVE_DEFAULT);
        expect("switch: words", Boolean.TRUE, NpcGround.onOff(" On "));
        MeshPlan both = MeshPlan.of(true, true);
        expect("plan: live and GPU keep the mesh, views later", "true,true", both.keepMesh + "," + both.viewsLater);
        MeshPlan cpu = MeshPlan.of(true, false);
        expect("plan: live with the processor keeps the mesh and draws the views now", "true,false", cpu.keepMesh + "," + cpu.viewsLater);
        MeshPlan off = MeshPlan.of(false, true);
        expect("plan: live off is the old picture path", "false,false", off.keepMesh + "," + off.viewsLater);
        String voice = read("src/local/pcphone/VoiceService.java");
        int mesh = voice.indexOf("trimmed.startsWith(\"config \" + NpcMeshSettings.PREFIX)");
        int ground = voice.indexOf("trimmed.startsWith(\"config npc-\")");
        expect("config: npc-mesh- lines go to their switches before the ground switches", true, mesh > 0 && mesh < ground);
        expect("config: set and refused with a message", true, body(voice, "private void setNpcMesh(").contains("NpcMeshSettings.set(this, command, value)")
            && body(voice, "private void setNpcMesh(").contains("put(\"where\", \"config\")"));
        expect("status: pcphone status", true, voice.contains("builder.put(\"npc_mesh_live\", NpcMeshSettings.live);")
            && voice.contains("builder.put(\"npc_figure_modes\", NpcStage.shared.figureModesText());"));
        String npc = read("src/local/pcphone/NpcCommand.java");
        expect("status: pcphone npc status", true, npc.contains(".put(\"npc_mesh_live\", NpcMeshSettings.live)") && npc.contains(".put(\"npc_figure_modes\", stage.figureModesText())"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("stage: loads the switches", true, body(stage, "void start(Context appContext)").contains("NpcMeshSettings.load(context);"));
        expect("stage: the plan from the switches", true, body(stage, "private void build(").contains("MeshPlan.of(NpcMeshSettings.live, ArDrawSettings.gpuOn(context))"));
        expect("stage: tray counts the views to come", true, body(stage, "List<Integer> trayViewCounts()").contains("figure.viewCount()"));
        expect("stage: no live mesh with the switch off", true, body(stage, "FigureMesh liveMeshFor(long id)").contains("!NpcMeshSettings.live"));
        String help = read("client/pcphone.js");
        expect("client help: both switches", true, help.contains("npc-mesh-live on|off") && help.contains("npc-mesh-shade on|off"));
    }

    private static void wiring() {
        String renderer = read("src/local/pcphone/ArMeshRenderer.java");
        expect("GL: indexed triangles, 16-bit", true, renderer.contains("GLES20.glDrawElements(GLES20.GL_TRIANGLES, parts.indexCounts[part], GLES20.GL_UNSIGNED_SHORT, 0)"));
        expect("GL: shaders checked with their logs", true, renderer.contains("glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS")
            && renderer.contains("glGetShaderInfoLog(shader)") && renderer.contains("glGetProgramiv(program, GLES20.GL_LINK_STATUS")
            && renderer.contains("glGetProgramInfoLog(program)"));
        expect("GL: a failed program shows the pictures", true, body(renderer, "static ArMeshRenderer create(").contains("catch (IllegalStateException failed)")
            && body(renderer, "boolean drawsMesh(").contains("plain.id != 0"));
        expect("GL: no depth buffer shows the pictures", true, body(renderer, "static ArMeshRenderer create(").contains("if (depthBits <= 0)"));
        expect("GL: uploaded once into buffers", true, renderer.contains("GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER")
            && renderer.contains("GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER") && renderer.contains("GLES20.GL_STATIC_DRAW"));
        expect("GL: upload logged", true, renderer.contains("\"npc mesh live id=%d triangles=%d parts=%d upload_ms=%d vram_mb=%.1f"));
        expect("GL: an upload error refuses the mesh", true, body(renderer, "private Uploaded uploadedFor(").contains("refuse(id, mesh"));
        expect("GL: depth test against itself only", true, body(renderer, "boolean draw(").contains("GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)")
            && body(renderer, "boolean draw(").contains("GLES20.glEnable(GLES20.GL_DEPTH_TEST)") && body(renderer, "boolean draw(").contains("GLES20.glDisable(GLES20.GL_DEPTH_TEST)"));
        expect("GL: a see-through mesh shows only its nearest surface", true, body(renderer, "boolean draw(").contains("if (alpha < 1) {")
            && body(renderer, "boolean draw(").contains("GLES20.glColorMask(false, false, false, false);"));
        expect("GL: buffers unbound for the sprites' client arrays", true, body(renderer, "boolean draw(").contains("GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)"));
        expect("GL: freed with the figure", true, body(renderer, "void keepOnly(").contains("delete(entry.getValue())") && body(renderer, "void release()").contains("delete(parts)"));
        expect("GL: shade only with the switch and for lit meshes", true, body(renderer, "boolean draw(").contains("NpcMeshSettings.shade && mesh.lit"));
        String vertex = MeshLive.VERTEX_SHADER;
        String fragment = MeshLive.FRAGMENT_SHADER;
        expect("GLSL: OpenGL ES 1.00 throughout (works in ES 2 and 3 contexts)", true, !vertex.contains("#version") && !fragment.contains("#version")
            && !vertex.contains(" in ") && !fragment.contains("texture(") && !vertex.contains("mat3(u_"));
        expect("GLSL: occlusion as the sprites", true, fragment.contains(ArOcclusion.shaderLines()));
        expect("GLSL: light match as the sprites", true, fragment.contains("min(v_colour * u_light, vec3(1.0))"));
        expect("GLSL: MeshRaster's light", true, vertex.contains(String.format(java.util.Locale.ROOT, "%.4f", MeshRaster.AMBIENT)));
        for (String uniform : uniforms(vertex + fragment)) {
            expect("GL: uniform " + uniform + " is set", true, renderer.contains("glGetUniformLocation(program, \"" + uniform + "\")"));
        }
        for (String attribute : new String[] {"a_position", "a_colour", "a_normal"}) {
            expect("GL: attribute " + attribute, true, vertex.contains("attribute") && vertex.contains(attribute) && renderer.contains("\"" + attribute + "\""));
        }
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        String drawMesh = body(gl, "private boolean drawMesh(");
        expect("frame: the mesh through this frame's view, the figure's model and this pane's projection", true,
            drawMesh.contains("MeshLive.multiply(viewNow, figure.model)") && drawMesh.contains("MeshLive.projection(cameraNow, turn, fit, width, height"));
        expect("frame: occlusion with this frame's depth", true, drawMesh.contains("depthReady") && drawMesh.contains("MeshLive.depthRows(fit, turn, depthCrop, height)"));
        String figures = body(gl, "private void drawFigures(");
        expect("frame: shadows first, then meshes and sprites in the far-to-near order", true,
            figures.indexOf("drawShadows(") >= 0 && figures.indexOf("drawShadows(") < figures.indexOf("drawMesh(figure"));
        expect("frame: outline over a mesh drawn with the sprite at alpha 0", true, figures.contains("useFigureProgram(asMesh ? 0f : alpha, light, matchLight)"));
        expect("frame: light factors to the mesh", true, figures.contains("drawMesh(figure, fit, width, height, turn, alpha, light)"));
        expect("frame: depth buffer cleared with the picture", true, body(gl, "private boolean drawInto(").contains("GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT"));
        expect("frame: buffers of gone figures freed", true, body(gl, "int draw(").contains("meshes.keepOnly(keptMeshes)") && body(gl, "void release()").contains("meshes.release()"));
        String vision = read("src/local/pcphone/ArVision.java");
        String each = body(vision, "private List<ArGlRenderer.Figure> figures(");
        expect("AR: the mesh when the renderer draws it, else the views", true, each.contains("renderer.drawsMesh(mesh)")
            && each.contains("NpcFigure.still(mesh.ground)") && each.contains("NpcStage.shared.blendFor(id, feet, cameraAt)"));
        expect("AR: placed as the sprite", true, each.contains("MeshLive.modelMatrix(feet, heightM, MeshLive.yawDegrees(NpcStage.shared.frontAzimuthFor(id)), lean,"));
        expect("AR: shadow and feet trim from the front picture", true, each.contains("NpcShadow.under(id, picture, feet, heightM, pose, model, shownTurn)")
            && each.contains("NpcFeet.shift(id, picture)"));
        expect("AR: every placed mesh kept, drawn or not", true, each.contains("kept.add(mesh)") && each.contains("renderer.keepMeshes(kept)"));
        expect("AR: draw cost and modes after each frame", true, body(vision, "private void drawGpu(").contains("meshesShown();")
            && body(vision, "private void meshesShown()").contains("ArMeter.mesh.add(") && body(vision, "private void meshesShown()").contains("NpcStage.shared.meshesDrawn(drawn)"));
        expect("AR: mesh line beside ar perf", true, body(vision, "private void logHeap()").contains("ArMeter.meshLine()"));
        expect("AR: a depth buffer when the live meshes may draw", true, vision.contains("OffscreenGl.create(ArDrawSettings.gpuOn(context) && NpcMeshSettings.live)"));
        String offscreen = read("src/local/pcphone/OffscreenGl.java");
        expect("EGL: asks for a depth buffer first, then goes without", true, offscreen.contains("EGL14.EGL_DEPTH_SIZE, depthBits")
            && offscreen.contains("int depthBits = withDepth && attempt < 2 ? DEPTH_BITS : 0;"));
        String figure = read("src/local/pcphone/NpcFigure.java");
        expect("views later: asked by every picture path", true, body(figure, "Blend blend(").contains("needViews();") && body(figure, "View facing(").contains("needViews();"));
        String made = read("src/local/pcphone/MeshFigures.java");
        String around = body(made, "private static Made around(");
        expect("views later: only the front drawn now", true, around.contains("new double[][] {angles[0]}") && around.contains("if (!plan.viewsLater)"));
        expect("views later: the rest from the kept mesh, front reused", true, around.contains("new MeshRaster(live.mesh, live.lit, live.textures == null ? null : live.textures.texels)")
            && around.contains("views.add(front);") && around.contains("draw(later, null, angles, 1, height, width, null, -1)"));
        expect("views later: the saved time logged", true, around.contains("\"npc mesh views skipped id=%d views=%d front_ms=%d saved_ms_est=%d triangles=%d\""));
        expect("views later: lazily drawn views logged", true, body(figure, "private void drawLater()").contains("\"npc mesh views later id=\""));
        String meshes = read("src/local/pcphone/NpcMeshes.java");
        expect("TripoSR: keeps the mesh by the plan, ground drawn from it", true, body(meshes, "private void drawViews(").contains("if (build.plan.keepMesh)")
            && body(meshes, "private void drawViews(").contains("raster.draw(0, MeshViews.HEIGHT_PX)"));
        expect("TripoSR: views later from the kept mesh", true, body(meshes, "private void drawViews(").contains("() -> aroundViews(new MeshRaster(kept.mesh, true), photo, null)"));
        String builders = read("src/local/pcphone/FigureBuilders.java");
        expect("builders: the plan reaches every mesh builder", true, builders.contains("new MeshFileBuilder(up, plan)") && builders.contains("new HullBuilder(cutout, hull, plan)")
            && builders.contains("new DepthFusionBuilder(cutout, hull, depth, plan)") && builders.contains("new TriposrBuilder(cutout, plan)"));
        expect("builders: a painted mesh coloured at its vertices", true, body(made, "private static FigureMesh keep(").contains("FigureMesh.painted(mesh, paint)"));
        expect("raster: unlit drawing for painted meshes", true, read("src/local/pcphone/MeshRaster.java").contains("float shade = shaded ? "));
    }

    private static List<String> uniforms(String source) {
        List<String> names = new ArrayList<>();
        Matcher found = Pattern.compile("uniform \\w+ (\\w+);").matcher(source);
        while (found.find()) {
            names.add(found.group(1));
        }
        return names;
    }

    private static void near(String name, double wanted, double actual, double tolerance) {
        checks++;
        if (!(Math.abs(wanted - actual) <= tolerance)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
