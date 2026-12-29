package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

// A 3D file in a chat bubble: its still front view (ChatModelStills) with the expand mark, and under it its label and
// "3D". Nothing turns in the chat, so the chat scrolls freely; a tap on the picture opens the full-screen viewer
// (ModelViewer), where it turns in every direction.
final class ModelView extends LinearLayout {

    private static final int CAPTION = Color.parseColor("#8A8AA8");
    private static final float MAX_HEIGHT_SHARE = 4f / 3f;

    ModelView(Context context, String title, ViewSet.Entry model, float radius) {
        super(context);
        setOrientation(VERTICAL);
        float density = context.getResources().getDisplayMetrics().density;
        String hash = ChatModels.storedHash(model.source);
        if (!title.isEmpty()) {
            TextView heading = new TextView(context);
            heading.setText(title);
            heading.setTextColor(Color.WHITE);
            heading.setTextSize(15f);
            LayoutParams below = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            below.bottomMargin = Math.round(4 * density);
            addView(heading, below);
        }
        Pane pane = new Pane(context, radius, ChatModelStills.aspect(context, hash));
        pane.setContentDescription(model.label.isEmpty() ? "3D view" : model.label);
        pane.setOnClickListener(tapped -> ModelViewer.show(context, hash, model.label));
        addView(pane, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = small(context, model.label);
        label.setGravity(Gravity.CENTER);
        row.addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(small(context, "3D"));
        LayoutParams under = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        under.topMargin = Math.round(2 * density);
        addView(row, under);
        Bitmap still = ChatModelStills.now(hash);
        if (still != null) {
            pane.show(still);
        } else {
            ChatModelStills.request(context, hash, pane::show);
        }
    }

    private static TextView small(Context context, String words) {
        TextView view = new TextView(context);
        view.setText(words);
        view.setTextColor(CAPTION);
        view.setTextSize(12f);
        return view;
    }

    private static final class Pane extends View {

        private final float radius;
        private final float density;
        private final ExpandMark mark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint empty = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final RectF shown = new RectF();
        private float aspect;
        private Bitmap bitmap;
        private boolean failed;

        Pane(Context context, float radius, float aspect) {
            super(context);
            this.radius = radius;
            this.aspect = aspect > 0f ? aspect : 1f;
            this.density = context.getResources().getDisplayMetrics().density;
            this.mark = new ExpandMark(density);
            empty.setColor(Color.parseColor("#2A2A3A"));
            words.setColor(CAPTION);
            words.setTextSize(13f * context.getResources().getDisplayMetrics().scaledDensity);
            words.setTextAlign(Paint.Align.CENTER);
        }

        void show(Bitmap still) {
            failed = still == null;
            bitmap = still;
            if (still != null) {
                paint.setShader(new BitmapShader(still, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                aspect = still.getWidth() / (float) still.getHeight();
                requestLayout();
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Math.round(280 * density) : MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(width, Math.round(Math.min(width / aspect, width * MAX_HEIGHT_SHARE)));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bitmap == null) {
                shown.set(0, 0, getWidth(), getHeight());
                canvas.drawRoundRect(shown, radius, radius, empty);
                canvas.drawText(failed ? "3D view could not be shown" : "Drawing the 3D view\u2026", getWidth() / 2f, getHeight() / 2f, words);
                mark.draw(canvas, shown);
                return;
            }
            float scale = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
            float width = bitmap.getWidth() * scale;
            float height = bitmap.getHeight() * scale;
            shown.set((getWidth() - width) / 2f, (getHeight() - height) / 2f, (getWidth() + width) / 2f, (getHeight() + height) / 2f);
            matrix.setScale(scale, scale);
            matrix.postTranslate(shown.left, shown.top);
            paint.getShader().setLocalMatrix(matrix);
            canvas.drawRoundRect(shown, radius, radius, paint);
            mark.draw(canvas, shown);
        }
    }
}
