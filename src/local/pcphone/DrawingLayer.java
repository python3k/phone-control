package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

// Draws one target's shapes on a Canvas. It never takes a touch, so taps reach the views below it. It redraws on its
// own only while a stroke is being traced on or fading out, or while the placing dot shows; otherwise only when the
// scene changes.
class DrawingLayer extends View implements DrawingBoard.Surface, DrawingBoard.VisionSurface {

    interface Area {
        // null while there is nothing to draw on (no camera picture yet); zoomed as the picture is shown, so shapes,
        // boxes and figures stay on their spot and scale with it
        PictureFit of(int width, int height);
    }

    private static final int LABEL_BACKDROP = 0xB0000000;
    private static final int VISION_YELLOW = 0xFFFFD400;
    private static final int VISION_COVER = 0xEB191923;
    private static final int VISION_OUTLINE = 0xE6000000;
    private static final int VISION_CHIP = 0xE014141E;
    private static final int VISION_CHIP_EDGE = 0xFF444444;

    private final Area area;
    private final float density;
    private int leftClear;
    private final float scaledDensity;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<DrawShape> shapes = new ArrayList<>();
    private List<VisionMark> marks = new ArrayList<>();
    private final Paint visionFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint visionLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint visionWords = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint visionOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint npcPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint layerPaint = new Paint();
    private final Matrix npcMatrix = new Matrix();
    private final android.graphics.Xfermode addMode = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD);
    private final Paint npcOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix shadowMatrix = new Matrix();
    private final java.util.Map<NpcGround.ShadowMask, android.graphics.Bitmap> maskPictures = new java.util.WeakHashMap<>();
    private final Paint bandOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] shownLight;
    private android.graphics.ColorFilter lightFilter;
    private final PlacingDot placingDot;
    // The handle beside the placing dot as last drawn (view pixels), for the pane's touch: turn (3D) or mirror (2D);
    // id 0 when none shows.
    private long turnHandleId;
    private boolean mirrorHandle;
    private float turnHandleX;
    private float turnHandleY;

    DrawingLayer(Context context, Area area) {
        super(context);
        this.area = area;
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        backdrop.setColor(LABEL_BACKDROP);
        npcOutline.setStyle(Paint.Style.STROKE);
        npcOutline.setColor(VISION_YELLOW);
        npcOutline.setStrokeWidth(1.5f * density);
        npcOutline.setPathEffect(new DashPathEffect(new float[] {6 * density, 4 * density}, 0));
        bandOutline.setStyle(Paint.Style.STROKE);
        bandOutline.setColor(android.graphics.Color.CYAN);
        bandOutline.setStrokeWidth(1.5f * density);
        placingDot = new PlacingDot(density);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override
    public void show(List<DrawShape> scene) {
        shapes = new ArrayList<>(scene);
        invalidate();
    }

    @Override
    public void showVision(List<VisionMark> wanted) {
        marks = new ArrayList<>(wanted);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long from = System.nanoTime();
        boolean ar = CameraService.arView() != null;
        drawContent(canvas);
        if (ar) {
            ArMeter.draw.add(System.nanoTime() - from);
        }
    }

    private void drawContent(Canvas canvas) {
        turnHandleId = 0;
        PictureFit fit = area.of(getWidth(), getHeight());
        ArView view = CameraService.arView();
        boolean figuresOnCanvas = fit != null && view != null && !view.gpu;
        List<NpcStage.Sprite> sprites = fit != null && view != null ? NpcStage.shared.sprites(view) : java.util.Collections.<NpcStage.Sprite>emptyList();
        if (fit == null || (shapes.isEmpty() && marks.isEmpty() && sprites.isEmpty())) {
            return;
        }
        boolean dotShown = false;
        long now = SystemClock.uptimeMillis();
        boolean moving = false;
        PictureFit visible = fit.visibleIn(getWidth(), getHeight());
        canvas.save();
        canvas.clipRect(visible.left, visible.top, visible.left + visible.width, visible.top + visible.height);
        NpcStage.Sprite movable = null;
        if (figuresOnCanvas) {
            drawShadows(canvas, sprites, fit);
        }
        for (NpcStage.Sprite sprite : sprites) {
            if (figuresOnCanvas) {
                drawNpc(canvas, sprite, fit);
            }
            if (sprite.movable) {
                movable = sprite;
            }
        }
        if (movable != null) {
            placingDot.draw(canvas, fit.x((float) movable.billboard.feetX), fit.y((float) movable.billboard.feetY), movable.guessed);
            dotShown = true;
            float dotX = fit.x((float) movable.billboard.feetX);
            float dotY = fit.y((float) movable.billboard.feetY);
            float handleX = PlacingDot.turnHandleX(dotX, density, visible.left, visible.left + visible.width);
            if (movable.turnable) {
                placingDot.drawTurnHandle(canvas, handleX, dotY);
            } else {
                placingDot.drawMirrorHandle(canvas, handleX, dotY);
            }
            mirrorHandle = !movable.turnable;
            turnHandleId = movable.id;
            turnHandleX = handleX;
            turnHandleY = dotY;
        }
        for (VisionMark mark : marks) {
            drawVision(canvas, mark, fit, visible);
        }
        for (DrawShape shape : shapes) {
            float alpha = shape.alphaAt(now);
            if (alpha <= 0f) {
                continue;
            }
            moving |= shape.animatingAt(now);
            drawShape(canvas, shape, fit, alpha, shape.progressAt(now));
        }
        canvas.restore();
        if (moving || dotShown) {
            postInvalidateOnAnimation();
        }
    }

    private void drawShape(Canvas canvas, DrawShape shape, PictureFit fit, float alpha, float progress) {
        float[] at = ShapePlacement.on(shape, fit);
        stroke.setColor(shape.color);
        stroke.setAlpha(Math.round(alphaOf(shape.color) * alpha));
        stroke.setStrokeWidth(shape.widthDp * density);
        switch (shape.kind) {
            case TEXT:
                drawLabel(canvas, shape.text, at[0], at[1], shape.sizeSp, shape.color, alpha, false);
                return;
            case LINE:
                canvas.drawLine(at[0], at[1], at[0] + (at[2] - at[0]) * progress, at[1] + (at[3] - at[1]) * progress, stroke);
                break;
            default:
                if (shape.hand) {
                    drawStroke(canvas, HandStroke.tracedPart(HandStroke.around(shape.kind, at[0], at[1], at[2], at[3], shape.seed()), progress));
                } else if (shape.kind == DrawShape.Kind.RECT) {
                    canvas.drawRect(at[0], at[1], at[2], at[3], stroke);
                } else {
                    canvas.drawOval(new RectF(at[0], at[1], at[2], at[3]), stroke);
                }
        }
        if (shape.label != null) {
            drawLabel(canvas, shape.label, at[0], at[1], 14f, shape.color, alpha, true);
        }
    }

    // Every figure's contact shadow before any figure: its mask picture mapped onto the footprint's four corners on the
    // floor, a perspective mapping, so the mask follows the camera model as GL's grid does.
    private void drawShadows(Canvas canvas, List<NpcStage.Sprite> sprites, PictureFit fit) {
        if (NpcGround.SHADOW_OFF.equals(NpcGroundSettings.shadow)) {
            return;
        }
        for (NpcStage.Sprite sprite : sprites) {
            if (sprite.shadow == null || sprite.shadow.mask == null) {
                continue;
            }
            android.graphics.Bitmap mask = maskPicture(sprite.shadow.mask);
            float maskWidth = mask.getWidth();
            float maskHeight = mask.getHeight();
            float[] from = {0, maskHeight, maskWidth, maskHeight, 0, 0, maskWidth, 0};
            float[] shares = sprite.shadow.corners();
            float[] corners = new float[8];
            for (int at = 0; at < 8; at += 2) {
                corners[at] = fit.x(shares[at]);
                corners[at + 1] = fit.y(shares[at + 1]);
            }
            if (!shadowMatrix.setPolyToPoly(from, 0, corners, 0, 4)) {
                continue;
            }
            shadowPaint.setAlpha(sprite.tracking ? 255 : 128);
            canvas.drawBitmap(mask, shadowMatrix, shadowPaint);
        }
    }

    // The mask as an alpha picture, row 0 (near) at the top, made once per mask.
    private android.graphics.Bitmap maskPicture(NpcGround.ShadowMask mask) {
        android.graphics.Bitmap picture = maskPictures.get(mask);
        if (picture == null) {
            int[] pixels = new int[mask.width * mask.height];
            for (int at = 0; at < pixels.length; at++) {
                pixels[at] = (mask.alpha[at] & 0xFF) << 24;
            }
            picture = android.graphics.Bitmap.createBitmap(pixels, mask.width, mask.height, android.graphics.Bitmap.Config.ARGB_8888);
            maskPictures.put(mask, picture);
        }
        return picture;
    }

    // The contact band's outline over the figure (debug), through the figure's own mapping.
    private void drawBand(Canvas canvas, NpcGround.Contact contact, float pictureWidth, float pictureHeight) {
        if (contact == null || !contact.found) {
            return;
        }
        float[] band = ArGlRenderer.bandRect(contact);
        float[] points = {
            band[0] * pictureWidth, band[1] * pictureHeight, band[2] * pictureWidth, band[1] * pictureHeight,
            band[2] * pictureWidth, band[3] * pictureHeight, band[0] * pictureWidth, band[3] * pictureHeight
        };
        npcMatrix.mapPoints(points);
        path.reset();
        path.moveTo(points[0], points[1]);
        path.lineTo(points[2], points[3]);
        path.lineTo(points[4], points[5]);
        path.lineTo(points[6], points[7]);
        path.close();
        canvas.drawPath(path, bandOutline);
    }

    // An NPC is a flat sprite facing the screen (NpcMath.spriteCorners, the rectangle long press tests and GL draws):
    // on its feet point, as tall as the line from feet to head, standing along the screen's up and turned around its
    // feet by the figure's lean; faded while AR tracking is lost. A thin dashed yellow outline while taps still move it.
    private void drawNpc(Canvas canvas, NpcStage.Sprite sprite, PictureFit fit) {
        float[] corners = ArGlRenderer.spriteOnSurface(sprite.billboard, sprite.widthPerHeight(), sprite.leanDegrees, sprite.footShift, fit);
        if (corners == null) {
            return;
        }
        int alpha = sprite.tracking ? 255 : 128;
        if (sprite.secondWeight <= 0) {
            npcPaint.setColorFilter(lightFilter());
            drawView(canvas, sprite, sprite.picture, fit, alpha, null);
        } else {
            drawBlended(canvas, sprite, fit, corners, alpha);
        }
        npcPaint.setColorFilter(null);
        if (NpcGroundSettings.debug && mapView(sprite, sprite.picture, fit)) {
            drawBand(canvas, NpcFeet.known(sprite.picture), sprite.picture.getWidth(), sprite.picture.getHeight());
        }
        if (sprite.movable) {
            path.reset();
            path.moveTo(corners[0], corners[1]);
            path.lineTo(corners[2], corners[3]);
            path.lineTo(corners[6], corners[7]);
            path.lineTo(corners[4], corners[5]);
            path.close();
            canvas.drawPath(path, npcOutline);
        }
    }

    // The room's light on the figure while the light switch is on: its red, green and blue scaled (no softening here,
    // only in GL); null otherwise.
    private android.graphics.ColorFilter lightFilter() {
        if (!NpcGroundSettings.light) {
            return null;
        }
        float[] light = NpcGroundSettings.lightFactors;
        if (light != shownLight) {
            shownLight = light;
            lightFilter = new android.graphics.ColorMatrixColorFilter(new float[] {
                light[0], 0, 0, 0, 0,
                0, light[1], 0, 0, 0,
                0, 0, light[2], 0, 0,
                0, 0, 0, 1, 0
            });
        }
        return lightFilter;
    }

    // Two views cross-faded, each at its own width on the same feet and head: in a layer of its own the first goes in
    // at (1 - weight) and the second is added at weight (premultiplied colours, so the sum is the mix), then the layer
    // is laid over the picture at the sprite's alpha, through the room's light filter.
    private void drawBlended(Canvas canvas, NpcStage.Sprite sprite, PictureFit fit, float[] corners, int alpha) {
        RectF bounds = new RectF(corners[0], corners[1], corners[0], corners[1]);
        for (int i = 2; i < corners.length; i += 2) {
            bounds.union(corners[i], corners[i + 1]);
        }
        layerPaint.setAlpha(alpha);
        layerPaint.setColorFilter(lightFilter());
        int layer = canvas.saveLayer(bounds, layerPaint);
        npcPaint.setColorFilter(null);
        drawView(canvas, sprite, sprite.picture, fit, Math.round(255 * (1 - (float) sprite.secondWeight)), null);
        drawView(canvas, sprite, sprite.second, fit, Math.round(255 * (float) sprite.secondWeight), addMode);
        canvas.restoreToCount(layer);
    }

    private void drawView(Canvas canvas, NpcStage.Sprite sprite, android.graphics.Bitmap view, PictureFit fit, int alpha,
                          android.graphics.Xfermode mode) {
        if (!mapView(sprite, view, fit)) {
            return;
        }
        npcPaint.setAlpha(alpha);
        npcPaint.setXfermode(mode);
        canvas.drawBitmap(view, npcMatrix, npcPaint);
        npcPaint.setXfermode(null);
    }

    // npcMatrix set to draw one view at its own width on the sprite's feet and head, with the same feet trim as the
    // whole sprite; false when the sprite is too small to draw.
    private boolean mapView(NpcStage.Sprite sprite, android.graphics.Bitmap view, PictureFit fit) {
        double widthPerHeight = NpcStage.Sprite.aspect(view);
        float[] own = ArGlRenderer.spriteOnSurface(sprite.billboard, widthPerHeight, sprite.leanDegrees,
            NpcFeet.inWidth(sprite.footShift, sprite.widthPerHeight(), widthPerHeight), fit);
        if (own == null) {
            return false;
        }
        float w = view.getWidth();
        float h = view.getHeight();
        npcMatrix.setPolyToPoly(new float[] {0, h, w, h, 0, 0, w, 0}, 0, own, 0, 4);
        return true;
    }

    // The vision overlay: text overlaid with its yellow translation, outlined in dark on a transparent background,
    // objects outlined in yellow with a small dark label, and the status chip at the top left.
    private void drawVision(Canvas canvas, VisionMark mark, PictureFit fit, PictureFit visible) {
        if (mark.kind == VisionMark.Kind.CHIP) {
            drawChip(canvas, mark.text, mark.dot, visible);
            return;
        }
        RectF box = new RectF(fit.x((float) mark.box.x), fit.y((float) mark.box.y),
            fit.x((float) (mark.box.x + mark.box.w)), fit.y((float) (mark.box.y + mark.box.h)));
        if (mark.kind == VisionMark.Kind.COVER) {
            float size = Math.max(9 * scaledDensity, Math.min(18 * scaledDensity, box.height() * 0.7f));
            visionWords.setTextSize(size);
            visionWords.setColor(VISION_YELLOW);
            visionWords.setTextAlign(Paint.Align.CENTER);
            String text = fitted(mark.text, visionWords, box.width() - 4 * density);
            Paint.FontMetrics metrics = visionWords.getFontMetrics();
            drawTranslation(canvas, text, box.centerX(), box.centerY() - (metrics.ascent + metrics.descent) / 2, size);
            visionWords.setTextAlign(Paint.Align.LEFT);
            return;
        }
        visionLine.setStyle(Paint.Style.STROKE);
        visionLine.setColor(VISION_YELLOW);
        visionLine.setStrokeWidth(2.5f * density);
        visionLine.setPathEffect(mark.dashed ? new DashPathEffect(new float[] {8 * density, 6 * density}, 0) : null);
        canvas.drawRoundRect(box, 6 * density, 6 * density, visionLine);
        visionLine.setPathEffect(null);
        visionWords.setTextSize(11 * scaledDensity);
        visionWords.setColor(VISION_YELLOW);
        String label = fitted(mark.text, visionWords, Math.max(box.width(), 120 * density));
        Paint.FontMetrics metrics = visionWords.getFontMetrics();
        float pad = 5 * density;
        float height = metrics.descent - metrics.ascent + 2 * density;
        float top = box.top - height - 2 * density >= fit.top ? box.top - height - 2 * density : box.top + 2 * density;
        RectF backing = new RectF(box.left, top, box.left + visionWords.measureText(label) + 2 * pad, top + height);
        visionFill.setColor(VISION_COVER);
        canvas.drawRoundRect(backing, 4 * density, 4 * density, visionFill);
        canvas.drawText(label, backing.left + pad, top + density - metrics.ascent, visionWords);
    }

    private void drawTranslation(Canvas canvas, String text, float x, float baseline, float size) {
        visionOutline.set(visionWords);
        visionOutline.setStyle(Paint.Style.STROKE);
        visionOutline.setStrokeJoin(Paint.Join.ROUND);
        visionOutline.setStrokeWidth(Math.max(2 * density, size * 0.18f));
        visionOutline.setColor(VISION_OUTLINE);
        canvas.drawText(text, x, baseline, visionOutline);
        canvas.drawText(text, x, baseline, visionWords);
    }

    // True when the handle drawn is the mirror handle (a 2D figure), false for the turn handle.
    boolean handleMirrors() {
        return mirrorHandle;
    }

    // The figure whose handle a press at (x, y) takes (view pixels), or 0: only while one is drawn.
    long turnHandleAt(float x, float y) {
        return turnHandleId != 0 && PlacingDot.onTurnHandle(x, y, turnHandleX, turnHandleY, density) ? turnHandleId : 0;
    }

    // The pane's figure list covers the left edge: the vision chip starts right of it (view pixels, 0 when no list).
    void keepLeftClear(int pixels) {
        if (pixels != leftClear) {
            leftClear = pixels;
            invalidate();
        }
    }

    private void drawChip(Canvas canvas, String text, int dot, PictureFit fit) {
        visionWords.setTextSize(12 * scaledDensity);
        visionWords.setColor(0xFFFFFFFF);
        Paint.FontMetrics metrics = visionWords.getFontMetrics();
        float pad = 10 * density;
        float inset = 8 * density;
        float dotRoom = dot == 0 ? 0 : 14 * density;
        String shown = fitted(text, visionWords, fit.width - 2 * inset - 2 * pad - dotRoom - Math.max(0, leftClear - fit.left - inset));
        float left = Math.max(fit.left + inset, leftClear);
        RectF chip = new RectF(left, fit.top + inset, left + visionWords.measureText(shown) + 2 * pad + dotRoom,
            fit.top + inset + metrics.descent - metrics.ascent + 10 * density);
        visionFill.setColor(VISION_CHIP);
        canvas.drawRoundRect(chip, chip.height() / 2, chip.height() / 2, visionFill);
        visionLine.setStyle(Paint.Style.STROKE);
        visionLine.setColor(VISION_CHIP_EDGE);
        visionLine.setStrokeWidth(density);
        canvas.drawRoundRect(chip, chip.height() / 2, chip.height() / 2, visionLine);
        if (dot != 0) {
            visionFill.setColor(dot);
            canvas.drawCircle(chip.left + pad + 4 * density, chip.centerY(), 4 * density, visionFill);
        }
        canvas.drawText(shown, chip.left + pad + dotRoom, chip.top + 5 * density - metrics.ascent, visionWords);
    }

    private static String fitted(String text, Paint paint, float width) {
        if (text == null) {
            return "";
        }
        if (paint.measureText(text) <= width) {
            return text;
        }
        int keep = paint.breakText(text, true, Math.max(0, width - paint.measureText("\u2026")), null);
        return text.substring(0, Math.max(0, keep)) + "\u2026";
    }

    private void drawStroke(Canvas canvas, float[] points) {
        if (points.length < 4) {
            return;
        }
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(points[i], points[i + 1]);
        }
        canvas.drawPath(path, stroke);
    }

    // A label sits just above its shape's top-left corner, or just inside when there is no room above.
    private void drawLabel(Canvas canvas, String text, float x, float y, float sizeSp, int color, float alpha, boolean above) {
        words.setTextSize(sizeSp * scaledDensity);
        words.setColor(color);
        words.setAlpha(Math.round(alphaOf(color) * alpha));
        backdrop.setAlpha(Math.round((LABEL_BACKDROP >>> 24) * alpha));
        Paint.FontMetrics metrics = words.getFontMetrics();
        float pad = 3 * density;
        float height = metrics.descent - metrics.ascent + 2 * pad;
        float width = words.measureText(text) + 2 * pad;
        float top = above && y - height >= 0 ? y - height : y;
        canvas.drawRoundRect(new RectF(x, top, x + width, top + height), pad, pad, backdrop);
        canvas.drawText(text, x + pad, top + pad - metrics.ascent, words);
    }

    private static int alphaOf(int argb) {
        return argb >>> 24;
    }
}
