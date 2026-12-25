package local.pcphone;

import android.content.Context;

final class StatusIcon {

    private StatusIcon() {
    }

    static int resource(Context context) {
        return drawable(context, "ic_stat_robot");
    }

    static int camera(Context context) {
        return drawable(context, "ic_stat_robot_camera");
    }

    private static int drawable(Context context, String name) {
        int icon = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
        return icon != 0 ? icon : android.R.drawable.ic_btn_speak_now;
    }
}
