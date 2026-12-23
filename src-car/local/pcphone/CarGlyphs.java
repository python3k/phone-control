package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;

import java.util.EnumMap;
import java.util.Map;

final class CarGlyphs {

    private static final int ICON_PX = 96;
    // A car screen picture travels to the host in a binder call, so it is kept small (RGB 565, at most this side).
    private static final int PICTURE_MAX_PX = 480;
    private static final int ROBOT_RED = 0xFFC62828;
    private static final int MOUTH_AMBER = 0xFFFFB300;
    private static final int ARMED_ORANGE = 0xFFFF9800;
    private static final int FIST_BROWN = 0xFF6D4C41;
    private static final int FIST_GLOW = 0xFFFF1744;

    private final Context context;
    private final Map<RemoteActivity, CarIcon> robots = new EnumMap<>(RemoteActivity.class);
    private final Map<GlyphView.Glyph, CarIcon> glyphs = new EnumMap<>(GlyphView.Glyph.class);
    private CarIcon stop;
    private CarIcon wrench;
    private CarIcon armedWrench;
    private CarIcon noPicture;
    private CarIcon picture;
    private int pictureId = -1;

    CarGlyphs(Context context) {
        this.context = context;
    }

    CarIcon robot(RemoteActivity activity) {
        CarIcon icon = robots.get(activity);
        if (icon == null) {
            icon = toIcon(drawRobot(activity));
            robots.put(activity, icon);
        }
        return icon;
    }

    CarIcon glyph(GlyphView.Glyph wanted) {
        CarIcon icon = glyphs.get(wanted);
        if (icon == null) {
            Bitmap bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            drawGlyph(new Canvas(bitmap), wanted, 0, ICON_PX, Color.WHITE);
            icon = toIcon(bitmap);
            glyphs.put(wanted, icon);
        }
        return icon;
    }

    CarIcon stop() {
        if (stop == null) {
            Bitmap bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(Color.WHITE);
            float inset = ICON_PX * 0.28f;
            new Canvas(bitmap).drawRoundRect(new RectF(inset, inset, ICON_PX - inset, ICON_PX - inset), ICON_PX * 0.06f, ICON_PX * 0.06f, white);
            stop = toIcon(bitmap);
        }
        return stop;
    }

    CarIcon wrench(boolean fixArmed) {
        if (wrench == null) {
            wrench = toIcon(drawWrench(false));
            armedWrench = toIcon(drawWrench(true));
        }
        return fixArmed ? armedWrench : wrench;
    }

    CarIcon picture(int id, CapturedPhoto photo) {
        if (photo == null) {
            if (noPicture == null) {
                noPicture = toIcon(drawNoPicture());
            }
            return noPicture;
        }
        if (id != pictureId || picture == null) {
            byte[] jpeg = photo.jpegAt(PhotoLevel.SMALL);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            picture = toIcon(fit(decoded));
            pictureId = id;
        }
        return picture;
    }

    private Bitmap fit(Bitmap decoded) {
        int longest = Math.max(decoded.getWidth(), decoded.getHeight());
        if (longest <= PICTURE_MAX_PX) {
            return decoded;
        }
        float scale = PICTURE_MAX_PX / (float) longest;
        return Bitmap.createScaledBitmap(decoded, Math.round(decoded.getWidth() * scale), Math.round(decoded.getHeight() * scale), true);
    }

    private Bitmap drawRobot(RemoteActivity activity) {
        Bitmap bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(ROBOT_RED);
        float body = ICON_PX * 0.8f;
        canvas.drawCircle(body / 2f, body / 2f, body / 2f, paint);
        GlyphView robot = new GlyphView(context);
        robot.setGlyph(GlyphView.Glyph.ROBOT);
        robot.setBackdrop(ROBOT_RED);
        if (activity == RemoteActivity.SPEAKING) {
            robot.setMouthColour(MOUTH_AMBER);
        }
        drawView(canvas, robot, body * 0.15f, body * 0.7f);
        GlyphView.Glyph badge = badgeOf(activity);
        if (activity == RemoteActivity.IDLE) {
            return bitmap;
        }
        float badgeSize = ICON_PX * 0.46f;
        float left = ICON_PX - badgeSize;
        paint.setColor(Color.BLACK);
        canvas.drawCircle(left + badgeSize / 2f, left + badgeSize / 2f, badgeSize / 2f, paint);
        if (activity == RemoteActivity.ACTING) {
            FistView fist = new FistView(context, false);
            fist.setLook(FIST_BROWN, FIST_GLOW, 1f);
            drawView(canvas, fist, left, badgeSize);
        } else if (activity == RemoteActivity.THINKING) {
            paint.setColor(Color.WHITE);
            for (int dot = -1; dot <= 1; dot++) {
                canvas.drawCircle(left + badgeSize / 2f + dot * badgeSize * 0.24f, left + badgeSize / 2f, badgeSize * 0.08f, paint);
            }
        } else {
            drawGlyph(canvas, badge, left + badgeSize * 0.15f, badgeSize * 0.7f, Color.WHITE);
        }
        return bitmap;
    }

    private static GlyphView.Glyph badgeOf(RemoteActivity activity) {
        switch (activity) {
            case LISTENING:
                return GlyphView.Glyph.MICROPHONE;
            case SEEING:
                return GlyphView.Glyph.EYE;
            case TRANSCRIBING:
                return GlyphView.Glyph.CAPTIONS;
            case SPEAKING:
                return GlyphView.Glyph.SPEAKER;
            case DIAGNOSING:
                return GlyphView.Glyph.WRENCH;
            case MIC_OFF:
                return GlyphView.Glyph.MICROPHONE_OFF;
            default:
                return GlyphView.Glyph.SPARK;
        }
    }

    private Bitmap drawWrench(boolean fixArmed) {
        Bitmap bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (fixArmed) {
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setColor(ARMED_ORANGE);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ICON_PX * 0.07f);
            canvas.drawCircle(ICON_PX / 2f, ICON_PX / 2f, ICON_PX * 0.44f, ring);
        }
        drawGlyph(canvas, GlyphView.Glyph.WRENCH, ICON_PX * 0.2f, ICON_PX * 0.6f, Color.WHITE);
        return bitmap;
    }

    private Bitmap drawNoPicture() {
        Bitmap bitmap = Bitmap.createBitmap(PICTURE_MAX_PX, PICTURE_MAX_PX * 3 / 4, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF303134);
        float eye = PICTURE_MAX_PX * 0.2f;
        drawGlyph(canvas, GlyphView.Glyph.EYE_OFF, (PICTURE_MAX_PX - eye) / 2f, eye, 0xFF9AA0A6, (bitmap.getHeight() - eye) / 2f);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(0xFFBDC1C6);
        text.setTextSize(PICTURE_MAX_PX * 0.06f);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("No picture yet", PICTURE_MAX_PX / 2f, bitmap.getHeight() * 0.78f, text);
        return bitmap;
    }

    private void drawGlyph(Canvas canvas, GlyphView.Glyph wanted, float left, float size, int colour) {
        drawGlyph(canvas, wanted, left, size, colour, left);
    }

    private void drawGlyph(Canvas canvas, GlyphView.Glyph wanted, float left, float size, int colour, float top) {
        GlyphView view = new GlyphView(context);
        view.setGlyph(wanted);
        view.setColour(colour);
        view.setBackdrop(Color.BLACK);
        drawView(canvas, view, left, size, top);
    }

    private static void drawView(Canvas canvas, View view, float left, float size) {
        drawView(canvas, view, left, size, left);
    }

    private static void drawView(Canvas canvas, View view, float left, float size, float top) {
        int pixels = Math.round(size);
        view.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, pixels, pixels);
        canvas.save();
        canvas.translate(left, top);
        view.draw(canvas);
        canvas.restore();
    }

    private static CarIcon toIcon(Bitmap bitmap) {
        return new CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build();
    }
}
