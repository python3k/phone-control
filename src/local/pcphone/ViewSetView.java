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
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// A set of views of one figure in a chat bubble, one at a time: drag sideways to turn around it as the finger moves, tap
// the picture for the full-screen viewer, which swipes through the same set. Under the picture the view's label and
// its place in the set. The picture area keeps the first view's shape, so the bubble does not jump while turning.
final class ViewSetView extends LinearLayout {

    private static final int CAPTION = Color.parseColor("#8A8AA8");
    private static final float MAX_HEIGHT_SHARE = 4f / 3f;
    private static final float MIN_STEP_DP = 12f;
    private static final float LEVEL_SHARE = 0.25f;
    private static final float MOST_ZOOM = 4f;
    private static final int REMEMBERED = 32;
    private static final Map<String, String> SHOWN = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > REMEMBERED;
        }
    };

    private final ViewSet set;
    private final String key;
    private final List<String> hashes = new ArrayList<>();
    private final Map<Integer, Bitmap> held = new HashMap<>();
    private final Pane pane;
    private final TextView label;
    private final TextView position;
    private int current;
    private int ringView = -1;

    ViewSetView(Context context, ViewSet set, String key, float radius) {
        super(context);
        this.set = set;
        this.key = key;
        setOrientation(VERTICAL);
        for (ViewSet.Entry entry : set.views) {
            hashes.add(ChatImages.storedHash(entry.source));
        }
        float density = context.getResources().getDisplayMetrics().density;
        if (!set.title.isEmpty()) {
            TextView title = new TextView(context);
            title.setText(set.title);
            title.setTextColor(Color.WHITE);
            title.setTextSize(15f);
            LayoutParams below = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            below.bottomMargin = Math.round(4 * density);
            addView(title, below);
        }
        pane = new Pane(context, radius, firstAspect(context));
        addView(pane, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        label = small(context);
        label.setGravity(Gravity.CENTER);
        position = small(context);
        row.addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(position);
        LayoutParams under = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        under.topMargin = Math.round(2 * density);
        addView(row, under);
        show(set.indexOfSource(key == null ? null : SHOWN.get(key)));
    }

    private void show(int index) {
        current = index;
        if (key != null) {
            SHOWN.put(key, set.views.get(index).source);
        }
        List<Integer> window = ViewSet.window(index, set.views.size());
        held.keySet().retainAll(window);
        Bitmap shown = held.get(index);
        String hash = hashes.get(index);
        if (shown == null && hash != null) {
            shown = ViewSetBitmaps.now(getContext(), hash);
            if (shown != null) {
                held.put(index, shown);
            }
        }
        pane.show(shown);
        for (int neighbour : window) {
            String neighbourHash = hashes.get(neighbour);
            if (neighbour != index && neighbourHash != null && !held.containsKey(neighbour)) {
                ViewSetBitmaps.prefetch(getContext(), neighbourHash, bitmap -> {
                    if (ViewSet.window(current, set.views.size()).contains(neighbour)) {
                        held.put(neighbour, bitmap);
                    }
                });
            }
        }
        String words = set.views.get(index).label;
        label.setText(shown == null ? (words.isEmpty() ? "" : words + "  ") + "(could not be shown)" : words);
        position.setText(ViewSet.position(index, set.views.size()));
        pane.setContentDescription(words.isEmpty() ? ViewSet.position(index, set.views.size()) : words);
    }

    private void turn(int by) {
        show(set.sideways(current, by));
    }

    private void tilt(int levels) {
        int next = set.tilt(current, levels, ringView);
        if (ViewSet.level(set.views.get(current)) == 0) {
            ringView = current;
        }
        show(next);
    }

    private void openViewer() {
        List<String> labels = new ArrayList<>();
        for (ViewSet.Entry entry : set.views) {
            labels.add(entry.label);
        }
        ImageViewer.showSet(getContext(), hashes, labels, current, this::show);
    }

    private float firstAspect(Context context) {
        for (String hash : hashes) {
            float aspect = hash == null ? 0f : ViewSetBitmaps.aspect(context, hash);
            if (aspect > 0f) {
                return aspect;
            }
        }
        return 1f;
    }

    private static TextView small(Context context) {
        TextView view = new TextView(context);
        view.setTextColor(CAPTION);
        view.setTextSize(12f);
        return view;
    }

    private final class Pane extends View {

        private final float radius;
        private final float aspect;
        private final float density;
        private final int slop;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint missing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final RectF shown = new RectF();
        private Bitmap bitmap;
        private float downX;
        private float downY;
        private boolean dragging;
        private boolean upright;
        private boolean pinched;
        private int turned;
        private float zoom = 1f;
        private float focusX;
        private float focusY;
        private final ScaleGestureDetector pinch;

        Pane(Context context, float radius, float aspect) {
            super(context);
            this.radius = radius;
            this.aspect = aspect;
            this.density = context.getResources().getDisplayMetrics().density;
            this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
            missing.setColor(Color.parseColor("#2A2A3A"));
            setClickable(true);
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    // Pinch enlarges around the fingers; pinching in shrinks back, never below the default size.
                    if (zoom <= 1f) {
                        focusX = detector.getFocusX();
                        focusY = detector.getFocusY();
                    }
                    zoom = ViewSet.clampZoom(zoom * detector.getScaleFactor(), MOST_ZOOM);
                    invalidate();
                    return true;
                }
            });
        }

        void show(Bitmap next) {
            bitmap = next;
            paint.setShader(next == null ? null : new BitmapShader(next, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Math.round(280 * density) : MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(width, Math.round(Math.min(width / aspect, width * MAX_HEIGHT_SHARE)));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            float dx = event.getX() - downX;
            float dy = event.getY() - downY;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    dragging = false;
                    pinched = false;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    // Two fingers: zoom only, no turning, no tap.
                    pinched = true;
                    dragging = false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pinched || event.getPointerCount() > 1) {
                        return true;
                    }
                    if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                        // The first clear direction decides: sideways turns around the figure, up or down tilts to the
                        // views from below or above. Without such views an up or down drag scrolls the chat.
                        upright = Math.abs(dy) > Math.abs(dx);
                        if (!upright || set.hasLevels()) {
                            dragging = true;
                            turned = 0;
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    }
                    if (dragging && !upright) {
                        // Turn while the finger moves: one sweep across the picture is one full turn around the figure.
                        int across = set.row(ViewSet.level(set.views.get(current))).size();
                        int steps = ViewSet.scrubSteps(dx, ViewSet.stepWidth(getWidth(), across, MIN_STEP_DP * density));
                        if (steps != turned) {
                            turn(steps - turned);
                            turned = steps;
                        }
                    } else if (dragging) {
                        // Dragging down shows the view from above, dragging up the view from below.
                        int levels = ViewSet.tiltSteps(dy, getHeight() * LEVEL_SHARE);
                        if (levels != turned) {
                            tilt(levels - turned);
                            turned = levels;
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging && !pinched && Math.abs(dx) <= slop && Math.abs(dy) <= slop) {
                        performClick();
                    }
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default:
                    return true;
            }
        }

        @Override
        public boolean performClick() {
            super.performClick();
            openViewer();
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bitmap == null) {
                shown.set(0, 0, getWidth(), getHeight());
                canvas.drawRoundRect(shown, radius, radius, missing);
                return;
            }
            float scale = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
            float width = bitmap.getWidth() * scale;
            float height = bitmap.getHeight() * scale;
            shown.set((getWidth() - width) / 2f, (getHeight() - height) / 2f, (getWidth() + width) / 2f, (getHeight() + height) / 2f);
            matrix.setScale(scale, scale);
            matrix.postTranslate(shown.left, shown.top);
            paint.getShader().setLocalMatrix(matrix);
            if (zoom > 1f) {
                // Enlarged around where the pinch started, kept inside the picture's own frame.
                canvas.save();
                canvas.clipRect(shown);
                canvas.scale(zoom, zoom, focusX, focusY);
                canvas.drawRect(shown, paint);
                canvas.restore();
                return;
            }
            canvas.drawRoundRect(shown, radius, radius, paint);
        }
    }
}
