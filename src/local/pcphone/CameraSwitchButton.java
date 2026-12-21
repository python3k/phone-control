package local.pcphone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

final class CameraSwitchButton {

    private static final int RED = 0xFFC62828;

    private CameraSwitchButton() {
    }

    // One red round button that moves the shared camera to the next back lens (wide, ultra-wide, tele, wide...).
    static TextView create(Context context, int sizeDp) {
        TextView button = new TextView(context);
        button.setText("\u21BB");
        button.setTextColor(Color.WHITE);
        button.setTextSize(sizeDp * 0.5f);
        button.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(RED);
        circle.setStroke(Math.max(1, (int) context.getResources().getDisplayMetrics().density), Color.WHITE);
        button.setBackground(circle);
        button.setContentDescription("Switch camera");
        button.setOnClickListener(view -> {
            CameraService service = CameraService.current;
            if (service != null) {
                service.switchLens();
            }
        });
        return button;
    }

    static FrameLayout.LayoutParams atRightEdge(Context context, int sizeDp, int marginDp) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams((int) (sizeDp * density), (int) (sizeDp * density));
        place.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        place.setMarginEnd((int) (marginDp * density));
        return place;
    }
}
