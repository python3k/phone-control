package local.pcphone;

import android.content.Context;

final class StatusIcon {

    private StatusIcon() {
    }

    static int resource(Context context) {
        int icon = context.getResources().getIdentifier("ic_stat_waves", "drawable", context.getPackageName());
        return icon != 0 ? icon : android.R.drawable.ic_btn_speak_now;
    }
}
