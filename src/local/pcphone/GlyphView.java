package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

final class GlyphView extends View {

    enum Glyph { SPARK, ROBOT, MICROPHONE, MICROPHONE_OFF, SPEAKER, SPEAKER_OFF, EYE, EYE_OFF, INTERVAL, INTERVAL_OFF, SNAPSHOT, TERMINAL, CAPTIONS, CAPTIONS_OFF, SCREENSHOT, WRENCH, COG, LENS_WIDE, LENS_ULTRA_WIDE, LENS_TELE, BACK, TRASH, CHEVRON_DOWN, SCAN, TRANSLATE, TRANSLATE_OFF, PERSON_ADD, ADD_3D, FULLSCREEN, FULLSCREEN_EXIT, ERASER, TURN_FIGURE, SELECT_ALL, CLOSE, VIDEO_CAMERA, POSE, SAVE, SEND, UNDO, REDO, RESET }

    private static final float GRID = 24f;
    private static final float LIT_BULB_RADIUS = 2.1f;
    private static final int BUTTON_RED = 0xFFC62828;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cutFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eyeFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint antennaFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouthFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float antennaRing;
    private final RectF rect = new RectF();
    private Glyph glyph = Glyph.SPARK;

    GlyphView(Context context) {
        super(context);
        fill.setColor(0xFFFFFFFF);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(0xFFFFFFFF);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        cut.setColor(BUTTON_RED);
        cut.setStyle(Paint.Style.STROKE);
        cut.setStrokeCap(Paint.Cap.ROUND);
        cutFill.setColor(BUTTON_RED);
        cutFill.setStyle(Paint.Style.FILL);
        // A new Paint starts opaque black; 0 means "not lit", so the robot starts as the original icon.
        eyeFill.setColor(0);
        mouthFill.setColor(0);
        antennaFill.setColor(0);
    }

    // The colour behind the icon, used for the gap a crossed-out icon cuts around its slash.
    void setBackdrop(int colour) {
        cut.setColor(colour);
        cutFill.setColor(colour);
        invalidate();
    }

    void setColour(int colour) {
        fill.setColor(colour);
        stroke.setColor(colour);
        invalidate();
    }

    // 0 draws the robot's eyes in the backdrop colour (idle).
    void setEyeColour(int colour) {
        if (colour == eyeFill.getColor()) {
            return;
        }
        eyeFill.setColor(colour);
        invalidate();
    }

    // The robot's antenna bulb as the connection light (antenna-bulb mockup, B2): a slightly bigger bulb in the given
    // colour inside a white ring of the given width, in grid units. 0 draws the plain white bulb.
    void setAntenna(int colour, float ringUnits) {
        if (colour == antennaFill.getColor() && ringUnits == antennaRing) {
            return;
        }
        antennaFill.setColor(colour);
        antennaRing = ringUnits;
        invalidate();
    }

    // 0 draws the robot's mouth in the backdrop colour (silent); a colour lights it while the voice speaks.
    void setMouthColour(int colour) {
        if (colour == mouthFill.getColor()) {
            return;
        }
        mouthFill.setColor(colour);
        invalidate();
    }

    void setGlyph(Glyph wanted) {
        if (wanted == glyph) {
            return;
        }
        glyph = wanted;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float unit = Math.min(getWidth(), getHeight()) / GRID;
        canvas.save();
        canvas.translate((getWidth() - GRID * unit) / 2f, (getHeight() - GRID * unit) / 2f);
        canvas.scale(unit, unit);
        if (glyph == Glyph.SPARK) {
            drawSpark(canvas);
        } else if (glyph == Glyph.ROBOT) {
            drawRobot(canvas);
        } else if (glyph == Glyph.LENS_WIDE) {
            drawIris(canvas, 8.6f);
        } else if (glyph == Glyph.LENS_TELE) {
            drawTele(canvas);
        } else if (glyph == Glyph.LENS_ULTRA_WIDE) {
            drawUltraWide(canvas);
        } else if (glyph == Glyph.MICROPHONE) {
            drawMicrophone(canvas);
        } else if (glyph == Glyph.MICROPHONE_OFF) {
            drawMicrophoneOff(canvas);
        } else if (glyph == Glyph.SPEAKER) {
            drawSpeaker(canvas, true);
        } else if (glyph == Glyph.SPEAKER_OFF) {
            drawSpeaker(canvas, false);
        } else if (glyph == Glyph.EYE) {
            drawEye(canvas, true);
        } else if (glyph == Glyph.EYE_OFF) {
            drawEye(canvas, false);
        } else if (glyph == Glyph.INTERVAL) {
            drawInterval(canvas, true);
        } else if (glyph == Glyph.INTERVAL_OFF) {
            drawInterval(canvas, false);
        } else if (glyph == Glyph.SNAPSHOT) {
            drawSnapshot(canvas);
        } else if (glyph == Glyph.TERMINAL) {
            drawTerminal(canvas);
        } else if (glyph == Glyph.SCREENSHOT) {
            drawScreenshot(canvas);
        } else if (glyph == Glyph.WRENCH) {
            drawWrench(canvas);
        } else if (glyph == Glyph.COG) {
            drawCog(canvas);
        } else if (glyph == Glyph.CAPTIONS) {
            drawCaptions(canvas, true);
        } else if (glyph == Glyph.CAPTIONS_OFF) {
            drawCaptions(canvas, false);
        } else if (glyph == Glyph.BACK) {
            drawBack(canvas);
        } else if (glyph == Glyph.TRASH) {
            drawTrash(canvas);
        } else if (glyph == Glyph.CHEVRON_DOWN) {
            drawChevronDown(canvas);
        } else if (glyph == Glyph.SCAN) {
            drawScan(canvas);
        } else if (glyph == Glyph.PERSON_ADD) {
            drawPersonAdd(canvas);
        } else if (glyph == Glyph.ADD_3D) {
            drawAdd3d(canvas);
        } else if (glyph == Glyph.FULLSCREEN) {
            drawFullscreen(canvas, false);
        } else if (glyph == Glyph.ERASER) {
            drawEraser(canvas);
        } else if (glyph == Glyph.FULLSCREEN_EXIT) {
            drawFullscreen(canvas, true);
        } else if (glyph == Glyph.TRANSLATE) {
            drawTranslate(canvas, true);
        } else if (glyph == Glyph.TRANSLATE_OFF) {
            drawTranslate(canvas, false);
        } else if (glyph == Glyph.TURN_FIGURE) {
            drawTurnFigure(canvas);
        } else if (glyph == Glyph.SELECT_ALL) {
            drawSelectAll(canvas);
        } else if (glyph == Glyph.CLOSE) {
            drawClose(canvas);
        } else if (glyph == Glyph.UNDO) {
            drawUndo(canvas, false);
        } else if (glyph == Glyph.REDO) {
            drawUndo(canvas, true);
        } else if (glyph == Glyph.RESET) {
            drawReset(canvas);
        } else if (glyph == Glyph.VIDEO_CAMERA) {
            drawVideoCamera(canvas);
        } else if (glyph == Glyph.POSE) {
            drawPose(canvas);
        } else if (glyph == Glyph.SAVE) {
            drawSave(canvas);
        } else if (glyph == Glyph.SEND) {
            drawSend(canvas);
        }
        canvas.restore();
    }

    // Undo (mockup U3_IN_TRAY, back at the camera pane's bottom): a hooked arrow turning back to the left; redo is the
    // same arrow mirrored.
    private void drawUndo(Canvas canvas, boolean redo) {
        canvas.save();
        if (redo) {
            canvas.scale(-1f, 1f, 12f, 12f);
        }
        Paint.Cap cap = stroke.getStrokeCap();
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(2.2f);
        Path hook = new Path();
        hook.moveTo(19.5f, 18.5f);
        hook.cubicTo(19.5f, 12f, 15.5f, 8.5f, 10f, 8.5f);
        hook.lineTo(8f, 8.5f);
        canvas.drawPath(hook, stroke);
        Path head = new Path();
        head.moveTo(3.5f, 8.5f);
        head.lineTo(9f, 4f);
        head.lineTo(9f, 13f);
        head.close();
        canvas.drawPath(head, fill);
        stroke.setStrokeCap(cap);
        canvas.restore();
    }

    // The NPC view's Camera mode (turn, tilt, zoom the view): a video camera, a rounded body with its lens cone on the right.
    private void drawVideoCamera(Canvas canvas) {
        stroke.setStrokeWidth(2.2f);
        rect.set(3f, 7f, 15.5f, 17f);
        canvas.drawRoundRect(rect, 2f, 2f, stroke);
        Path lens = new Path();
        lens.moveTo(15f, 12f);
        lens.lineTo(21.5f, 7.5f);
        lens.lineTo(21.5f, 16.5f);
        lens.close();
        canvas.drawPath(lens, fill);
    }

    // The NPC view's Pose mode (move her limbs): a stick figure with one arm raised.
    private void drawPose(Canvas canvas) {
        Paint.Cap cap = stroke.getStrokeCap();
        stroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawCircle(12f, 4.6f, 2.6f, fill);
        stroke.setStrokeWidth(2.6f);
        canvas.drawLine(12f, 8.6f, 12f, 14.2f, stroke);
        stroke.setStrokeWidth(2.2f);
        canvas.drawLine(12f, 9.4f, 5.8f, 4.8f, stroke);
        canvas.drawLine(12f, 9.4f, 18f, 13f, stroke);
        stroke.setStrokeWidth(2.4f);
        canvas.drawLine(12f, 14.2f, 8f, 21f, stroke);
        canvas.drawLine(12f, 14.2f, 16.2f, 21f, stroke);
        stroke.setStrokeCap(cap);
    }

    // Save pose: a floppy disk, outline with its shutter at the top and the hub below.
    private void drawSave(Canvas canvas) {
        stroke.setStrokeWidth(2.2f);
        rect.set(3.5f, 3.5f, 20.5f, 20.5f);
        canvas.drawRoundRect(rect, 2.5f, 2.5f, stroke);
        rect.set(7.5f, 3.5f, 15.5f, 9.2f);
        canvas.drawRoundRect(rect, 0.8f, 0.8f, fill);
        canvas.drawCircle(12f, 15f, 2.8f, fill);
    }

    // Send: a filled arrowhead pointing right with a notch at its back.
    private void drawSend(Canvas canvas) {
        Path arrow = new Path();
        arrow.moveTo(3f, 3.5f);
        arrow.lineTo(21.5f, 12f);
        arrow.lineTo(3f, 20.5f);
        arrow.lineTo(8.5f, 12f);
        arrow.close();
        canvas.drawPath(arrow, fill);
    }

    // Reset (back to how the figure was placed): one circle arrow running anticlockwise from the top almost all the way
    // round, its head at the top pointing left, around a dot, the start it goes back to.
    private void drawReset(Canvas canvas) {
        float radius = 7f;
        float centreY = 12.5f;
        Paint.Cap cap = stroke.getStrokeCap();
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(2.2f);
        rect.set(12f - radius, centreY - radius, 12f + radius, centreY + radius);
        canvas.drawArc(rect, 270f, 300f, false, stroke);
        float topY = centreY - radius;
        Path head = new Path();
        head.moveTo(12f - 3.6f, topY);
        head.lineTo(12f, topY - 3.2f);
        head.lineTo(12f, topY + 3.2f);
        head.close();
        canvas.drawPath(head, fill);
        canvas.drawCircle(12f, centreY, 2f, fill);
        stroke.setStrokeCap(cap);
    }

    // Circular arrows (the figure turn button): two arcs of one circle, each ending in a filled arrowhead, both
    // pointing clockwise.
    private void drawTurnFigure(Canvas canvas) {
        float radius = 7f;
        stroke.setStrokeWidth(2.2f);
        rect.set(12f - radius, 12f - radius, 12f + radius, 12f + radius);
        for (float start : new float[] {200f, 20f}) {
            float sweep = 120f;
            canvas.drawArc(rect, start, sweep, false, stroke);
            double end = Math.toRadians(start + sweep);
            float x = 12f + radius * (float) Math.cos(end);
            float y = 12f + radius * (float) Math.sin(end);
            float tangentX = -(float) Math.sin(end);
            float tangentY = (float) Math.cos(end);
            float outX = (float) Math.cos(end);
            float outY = (float) Math.sin(end);
            Path head = new Path();
            head.moveTo(x + tangentX * 3.2f, y + tangentY * 3.2f);
            head.lineTo(x + outX * 3f, y + outY * 3f);
            head.lineTo(x - outX * 3f, y - outY * 3f);
            head.close();
            canvas.drawPath(head, fill);
        }
    }

    // Select all: a ticked box in front of a second box, the corner of which shows behind it.
    private void drawSelectAll(Canvas canvas) {
        Paint.Join join = stroke.getStrokeJoin();
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        Path behind = new Path();
        behind.moveTo(7f, 5f);
        behind.quadTo(7f, 3f, 9.5f, 3f);
        behind.lineTo(18.5f, 3f);
        behind.quadTo(21f, 3f, 21f, 5.5f);
        behind.lineTo(21f, 14.5f);
        behind.quadTo(21f, 17f, 19f, 17f);
        canvas.drawPath(behind, stroke);
        rect.set(3f, 7f, 17f, 21f);
        canvas.drawRoundRect(rect, 2.5f, 2.5f, stroke);
        stroke.setStrokeWidth(2.2f);
        Path tick = new Path();
        tick.moveTo(6.5f, 14.2f);
        tick.lineTo(9.2f, 16.9f);
        tick.lineTo(13.8f, 11.6f);
        canvas.drawPath(tick, stroke);
        stroke.setStrokeJoin(join);
    }

    private void drawClose(Canvas canvas) {
        stroke.setStrokeWidth(2.4f);
        canvas.drawLine(6f, 6f, 18f, 18f, stroke);
        canvas.drawLine(18f, 6f, 6f, 18f, stroke);
    }

    private void drawBack(Canvas canvas) {
        Paint.Join join = stroke.getStrokeJoin();
        stroke.setStrokeWidth(1.8f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        android.graphics.Path chevron = new android.graphics.Path();
        chevron.moveTo(15f, 5f);
        chevron.lineTo(8f, 12f);
        chevron.lineTo(15f, 19f);
        canvas.drawPath(chevron, stroke);
        stroke.setStrokeJoin(join);
    }

    private void drawChevronDown(Canvas canvas) {
        Paint.Join join = stroke.getStrokeJoin();
        stroke.setStrokeWidth(2.4f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        Path chevron = new Path();
        chevron.moveTo(5.5f, 9f);
        chevron.lineTo(12f, 15.5f);
        chevron.lineTo(18.5f, 9f);
        canvas.drawPath(chevron, stroke);
        stroke.setStrokeJoin(join);
    }

    private void drawTrash(Canvas canvas) {
        Paint.Join join = stroke.getStrokeJoin();
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2.2f);
        Path handle = new Path();
        handle.moveTo(9f, 5.5f);
        handle.lineTo(9f, 3f);
        handle.lineTo(15f, 3f);
        handle.lineTo(15f, 5.5f);
        canvas.drawPath(handle, stroke);
        canvas.drawLine(3.5f, 6f, 20.5f, 6f, stroke);
        Path bin = new Path();
        bin.moveTo(5.5f, 9f);
        bin.lineTo(6.8f, 21f);
        bin.lineTo(17.2f, 21f);
        bin.lineTo(18.5f, 9f);
        canvas.drawPath(bin, stroke);
        stroke.setStrokeWidth(1.8f);
        canvas.drawLine(10f, 11.5f, 10f, 18f, stroke);
        canvas.drawLine(14f, 11.5f, 14f, 18f, stroke);
        stroke.setStrokeJoin(join);
    }

    private void drawSpark(Canvas canvas) {
        stroke.setStrokeWidth(2.4f);
        for (int index = 0; index < 4; index++) {
            canvas.save();
            canvas.rotate(index * 45f, 12f, 12f);
            canvas.drawLine(12f, 2.5f, 12f, 21.5f, stroke);
            canvas.restore();
        }
    }

    private void drawRobot(Canvas canvas) {
        stroke.setStrokeWidth(1.6f);
        canvas.drawLine(12f, 3.2f, 12f, 6.5f, stroke);
        if (antennaFill.getColor() == 0) {
            canvas.drawCircle(12f, 2.6f, 1.5f, fill);
        } else {
            canvas.drawCircle(12f, 2.6f, LIT_BULB_RADIUS + antennaRing, fill);
            canvas.drawCircle(12f, 2.6f, LIT_BULB_RADIUS, antennaFill);
        }
        rect.set(2.4f, 10.5f, 4.6f, 15f);
        canvas.drawRoundRect(rect, 0.8f, 0.8f, fill);
        rect.set(19.4f, 10.5f, 21.6f, 15f);
        canvas.drawRoundRect(rect, 0.8f, 0.8f, fill);
        rect.set(4.8f, 6.5f, 19.2f, 20f);
        canvas.drawRoundRect(rect, 3.2f, 3.2f, fill);
        Paint eye = eyeFill.getColor() == 0 ? cutFill : eyeFill;
        canvas.drawCircle(9f, 11.8f, 1.9f, eye);
        canvas.drawCircle(15f, 11.8f, 1.9f, eye);
        rect.set(8.5f, 15.4f, 15.5f, 17.2f);
        canvas.drawRoundRect(rect, 0.9f, 0.9f, mouthFill.getColor() == 0 ? cutFill : mouthFill);
    }

    private void drawMicrophone(Canvas canvas) {
        rect.set(9f, 3f, 15f, 14f);
        canvas.drawRoundRect(rect, 3f, 3f, fill);
        stroke.setStrokeWidth(2f);
        rect.set(5.5f, 4.5f, 18.5f, 17.5f);
        canvas.drawArc(rect, 0f, 180f, false, stroke);
        canvas.drawLine(12f, 17.5f, 12f, 21f, stroke);
    }

    private void drawMicrophoneOff(Canvas canvas) {
        drawMicrophone(canvas);
        cut.setStrokeWidth(5.2f);
        canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
        stroke.setStrokeWidth(2.4f);
        canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
    }

    private void drawSpeaker(Canvas canvas, boolean on) {
        Path body = new Path();
        body.moveTo(3.5f, 9f);
        body.lineTo(7.5f, 9f);
        body.lineTo(12.5f, 5f);
        body.lineTo(12.5f, 19f);
        body.lineTo(7.5f, 15f);
        body.lineTo(3.5f, 15f);
        body.close();
        canvas.drawPath(body, fill);
        stroke.setStrokeWidth(2f);
        rect.set(11f, 8f, 19f, 16f);
        canvas.drawArc(rect, -50f, 100f, false, stroke);
        if (on) {
            rect.set(9f, 4.5f, 23f, 19.5f);
            canvas.drawArc(rect, -50f, 100f, false, stroke);
            return;
        }
        cut.setStrokeWidth(5.2f);
        canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
        stroke.setStrokeWidth(2.4f);
        canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
    }

    private void drawEye(Canvas canvas, boolean open) {
        Path outline = new Path();
        outline.moveTo(2.5f, 12f);
        outline.quadTo(12f, 2f, 21.5f, 12f);
        outline.quadTo(12f, 22f, 2.5f, 12f);
        outline.close();
        stroke.setStrokeWidth(2f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(outline, stroke);
        canvas.drawCircle(12f, 12f, 3.2f, fill);
        if (!open) {
            cut.setStrokeWidth(5.2f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
            stroke.setStrokeWidth(2.4f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
        }
    }

    private void drawTerminal(Canvas canvas) {
        stroke.setStrokeWidth(2f);
        canvas.drawRoundRect(new RectF(3f, 4.5f, 21f, 19.5f), 2.5f, 2.5f, stroke);
        Path prompt = new Path();
        prompt.moveTo(7f, 9f);
        prompt.lineTo(10.5f, 12f);
        prompt.lineTo(7f, 15f);
        stroke.setStrokeWidth(2.2f);
        canvas.drawPath(prompt, stroke);
        canvas.drawLine(12.5f, 15.5f, 17f, 15.5f, stroke);
    }

    private void drawScreenshot(Canvas canvas) {
        stroke.setStrokeWidth(2.2f);
        Path corners = new Path();
        corners.moveTo(4f, 9f);
        corners.lineTo(4f, 4f);
        corners.lineTo(9f, 4f);
        corners.moveTo(15f, 4f);
        corners.lineTo(20f, 4f);
        corners.lineTo(20f, 9f);
        corners.moveTo(20f, 15f);
        corners.lineTo(20f, 20f);
        corners.lineTo(15f, 20f);
        corners.moveTo(9f, 20f);
        corners.lineTo(4f, 20f);
        corners.lineTo(4f, 15f);
        canvas.drawPath(corners, stroke);
    }

    private void drawWrench(Canvas canvas) {
        stroke.setStrokeWidth(2.4f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(5f, 19f, 12.6f, 11.4f, stroke);
        rect.set(11.5f, 3.5f, 20.5f, 12.5f);
        canvas.drawArc(rect, -5f, 280f, false, stroke);
    }

    private void drawCog(Canvas canvas) {
        stroke.setStrokeWidth(2.2f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawCircle(12f, 12f, 5.6f, stroke);
        canvas.drawCircle(12f, 12f, 2f, stroke);
        for (int tooth = 0; tooth < 8; tooth++) {
            double angle = Math.PI * tooth / 4;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            canvas.drawLine(12f + 6.4f * cos, 12f + 6.4f * sin, 12f + 9f * cos, 12f + 9f * sin, stroke);
        }
    }

    private void drawCaptions(Canvas canvas, boolean on) {
        stroke.setStrokeWidth(2f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        rect.set(3f, 5f, 21f, 19f);
        canvas.drawRoundRect(rect, 2.5f, 2.5f, stroke);
        Path letters = new Path();
        letters.arcTo(new RectF(6.6f, 9.6f, 11.4f, 14.4f), -40f, -280f, true);
        letters.arcTo(new RectF(12.6f, 9.6f, 17.4f, 14.4f), -40f, -280f, true);
        canvas.drawPath(letters, stroke);
        if (!on) {
            cut.setStrokeWidth(5.2f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
            stroke.setStrokeWidth(2.4f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
        }
    }

    private void drawInterval(Canvas canvas, boolean running) {
        Path loops = new Path();
        loops.moveTo(12f, 12f);
        loops.cubicTo(9.5f, 7f, 3f, 7f, 3f, 12f);
        loops.cubicTo(3f, 17f, 9.5f, 17f, 12f, 12f);
        loops.cubicTo(14.5f, 7f, 21f, 7f, 21f, 12f);
        loops.cubicTo(21f, 17f, 14.5f, 17f, 12f, 12f);
        stroke.setStrokeWidth(2.4f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(loops, stroke);
        if (!running) {
            cut.setStrokeWidth(5.2f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
            stroke.setStrokeWidth(2.4f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
        }
    }

    // Lens icons (mockup L1_IRIS): an aperture ring with four blades, so the lens button never looks like the
    // take-a-picture camera.
    private void drawIris(Canvas canvas, float radius) {
        stroke.setStrokeWidth(2f);
        canvas.drawCircle(12f, 12f, radius, stroke);
        stroke.setStrokeWidth(1.6f);
        for (int blade = 0; blade < 4; blade++) {
            canvas.save();
            canvas.rotate(blade * 90f, 12f, 12f);
            canvas.drawLine(12f, 12f - radius, 12f + 0.4f * radius, 12f - 0.2f * radius, stroke);
            canvas.restore();
        }
    }

    // A smaller iris between two side arcs: wider.
    private void drawUltraWide(Canvas canvas) {
        drawIris(canvas, 7f);
        stroke.setStrokeWidth(1.8f);
        rect.set(1.6f, 1.6f, 22.4f, 22.4f);
        canvas.drawArc(rect, -36f, 72f, false, stroke);
        canvas.drawArc(rect, 144f, 72f, false, stroke);
    }

    // A lens ring with a smaller glass inside and a magnifier handle: zoomed in.
    private void drawTele(Canvas canvas) {
        stroke.setStrokeWidth(2f);
        canvas.drawCircle(10.5f, 10.5f, 7.2f, stroke);
        stroke.setStrokeWidth(1.8f);
        canvas.drawCircle(10.5f, 10.5f, 3.4f, stroke);
        stroke.setStrokeWidth(2.6f);
        canvas.drawLine(15.8f, 15.8f, 20.6f, 20.6f, stroke);
    }

    private void drawSnapshot(Canvas canvas) {
        stroke.setStrokeWidth(2f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        rect.set(3f, 7f, 21f, 20f);
        canvas.drawRoundRect(rect, 2.5f, 2.5f, stroke);
        canvas.drawLine(8f, 7f, 9.5f, 4.5f, stroke);
        canvas.drawLine(9.5f, 4.5f, 14.5f, 4.5f, stroke);
        canvas.drawLine(14.5f, 4.5f, 16f, 7f, stroke);
        canvas.drawCircle(12f, 13.5f, 3.6f, fill);
    }

    // Add an NPC from a picture: a standing figure (head and shoulders) with a plus at its lower right.
    private void drawPersonAdd(Canvas canvas) {
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        canvas.drawCircle(9.5f, 7f, 3.6f, stroke);
        Path body = new Path();
        body.moveTo(2.8f, 21f);
        body.cubicTo(2.8f, 15.6f, 5.6f, 13.2f, 9.5f, 13.2f);
        body.cubicTo(11.6f, 13.2f, 13.3f, 13.9f, 14.4f, 15.2f);
        canvas.drawPath(body, stroke);
        stroke.setStrokeWidth(2.2f);
        canvas.drawLine(18.2f, 14.2f, 18.2f, 21.6f, stroke);
        canvas.drawLine(14.5f, 17.9f, 21.9f, 17.9f, stroke);
    }

    // 3D+ (layout C1): "3D" in strokes as thick as the other glyphs, a small plus at the top right.
    private void drawAdd3d(Canvas canvas) {
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        Path three = new Path();
        three.moveTo(3.2f, 10f);
        three.cubicTo(4f, 7.6f, 9f, 7.6f, 9f, 10.8f);
        three.cubicTo(9f, 12.9f, 7.2f, 13.6f, 5.8f, 13.6f);
        three.cubicTo(7.6f, 13.6f, 9.4f, 14.5f, 9.4f, 16.7f);
        three.cubicTo(9.4f, 20.4f, 4f, 20.6f, 3f, 18.3f);
        canvas.drawPath(three, stroke);
        Path d = new Path();
        d.moveTo(11.8f, 8.6f);
        d.lineTo(13.4f, 8.6f);
        d.cubicTo(18.4f, 8.6f, 18.4f, 19.6f, 13.4f, 19.6f);
        d.lineTo(11.8f, 19.6f);
        d.close();
        canvas.drawPath(d, stroke);
        stroke.setStrokeWidth(2.2f);
        canvas.drawLine(20.2f, 2.8f, 20.2f, 8.2f, stroke);
        canvas.drawLine(17.5f, 5.5f, 22.9f, 5.5f, stroke);
    }

    // Camera full screen (mockup P1_IN_COLUMN): four corners pointing out; leaving it, the same corners pointing in.
    private void drawFullscreen(Canvas canvas, boolean leaving) {
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2.2f);
        float edgeNear = 4f;
        float edgeFar = 20f;
        float innerNear = 9.5f;
        float innerFar = 14.5f;
        float cornerNear = leaving ? innerNear : edgeNear;
        float cornerFar = leaving ? innerFar : edgeFar;
        float armNear = leaving ? edgeNear : innerNear;
        float armFar = leaving ? edgeFar : innerFar;
        Path corners = new Path();
        corners.moveTo(armNear, cornerNear);
        corners.lineTo(cornerNear, cornerNear);
        corners.lineTo(cornerNear, armNear);
        corners.moveTo(armFar, cornerNear);
        corners.lineTo(cornerFar, cornerNear);
        corners.lineTo(cornerFar, armNear);
        corners.moveTo(cornerFar, armFar);
        corners.lineTo(cornerFar, cornerFar);
        corners.lineTo(armFar, cornerFar);
        corners.moveTo(armNear, cornerFar);
        corners.lineTo(cornerNear, cornerFar);
        corners.lineTo(cornerNear, armFar);
        canvas.drawPath(corners, stroke);
    }

    // Remove the figure: an eraser block tilted down to the left, its rubber end filled and its body hollow, above a
    // short erased line.
    private void drawEraser(Canvas canvas) {
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        canvas.save();
        canvas.rotate(-45f, 12.5f, 10.5f);
        rect.set(6f, 8f, 19f, 13f);
        canvas.drawRoundRect(rect, 0.9f, 0.9f, stroke);
        Path rubber = new Path();
        rect.set(5f, 7f, 10.5f, 14f);
        rubber.addRoundRect(rect, new float[] {1.8f, 1.8f, 0f, 0f, 0f, 0f, 1.8f, 1.8f}, Path.Direction.CW);
        canvas.drawPath(rubber, fill);
        canvas.restore();
        canvas.drawLine(12.5f, 20.5f, 21f, 20.5f, stroke);
    }

    // Vision transcription (mockup V1_SCAN): a small picture, a sun and mountains, inside four scan-corner brackets.
    private void drawScan(Canvas canvas) {
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f);
        Path corners = new Path();
        corners.moveTo(2.6f, 6.5f);
        corners.lineTo(2.6f, 2.6f);
        corners.lineTo(6.5f, 2.6f);
        corners.moveTo(17.5f, 2.6f);
        corners.lineTo(21.4f, 2.6f);
        corners.lineTo(21.4f, 6.5f);
        corners.moveTo(21.4f, 17.5f);
        corners.lineTo(21.4f, 21.4f);
        corners.lineTo(17.5f, 21.4f);
        corners.moveTo(6.5f, 21.4f);
        corners.lineTo(2.6f, 21.4f);
        corners.lineTo(2.6f, 17.5f);
        canvas.drawPath(corners, stroke);
        stroke.setStrokeWidth(1.7f);
        rect.set(6f, 7.5f, 18f, 16.5f);
        canvas.drawRoundRect(rect, 1.3f, 1.3f, stroke);
        canvas.drawCircle(9.5f, 10.6f, 1.4f, fill);
        Path mountains = new Path();
        mountains.moveTo(7f, 15.4f);
        mountains.lineTo(10.3f, 12.9f);
        mountains.lineTo(12.9f, 14.6f);
        mountains.lineTo(15.3f, 12.1f);
        mountains.lineTo(17.2f, 14.6f);
        stroke.setStrokeWidth(1.4f);
        canvas.drawPath(mountains, stroke);
    }

    // Translation, as before commit 702d3a7: a Chinese character and a Latin A; crossed out when off.
    private void drawTranslate(Canvas canvas, boolean on) {
        fill.setTextAlign(Paint.Align.CENTER);
        fill.setTextSize(11f);
        canvas.drawText("\u6587", 8f, 11.5f, fill);
        fill.setTextSize(12f);
        canvas.drawText("A", 16.5f, 20.5f, fill);
        if (!on) {
            cut.setStrokeWidth(5.2f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, cut);
            stroke.setStrokeWidth(2.4f);
            canvas.drawLine(4.5f, 3.5f, 19.5f, 20.5f, stroke);
        }
    }
}
