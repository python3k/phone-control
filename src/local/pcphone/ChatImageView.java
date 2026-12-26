package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

// An image in a chat bubble: as wide as the bubble may grow, its own aspect ratio, rounded corners like a chart. A very
// tall image is capped at MAX_HEIGHT_SHARE of the width and drawn whole, centred, narrower.
final class ChatImageView extends View {

    private static final float MAX_HEIGHT_SHARE = 4f / 3f;
    private static final int UNSPECIFIED_WIDTH_DP = 280;

    private final Bitmap bitmap;
    private final float radius;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF shown = new RectF();

    ChatImageView(Context context, Bitmap bitmap, float radius, String description) {
        super(context);
        this.bitmap = bitmap;
        this.radius = radius;
        this.density = context.getResources().getDisplayMetrics().density;
        paint.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        setContentDescription(description);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Math.round(UNSPECIFIED_WIDTH_DP * density) : MeasureSpec.getSize(widthMeasureSpec);
        float natural = width * (float) bitmap.getHeight() / bitmap.getWidth();
        setMeasuredDimension(width, Math.round(Math.min(natural, width * MAX_HEIGHT_SHARE)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float width = bitmap.getWidth() * scale;
        float height = bitmap.getHeight() * scale;
        shown.set((getWidth() - width) / 2f, (getHeight() - height) / 2f, (getWidth() + width) / 2f, (getHeight() + height) / 2f);
        matrix.setScale(scale, scale);
        matrix.postTranslate(shown.left, shown.top);
        paint.getShader().setLocalMatrix(matrix);
        canvas.drawRoundRect(shown, radius, radius, paint);
    }
}
