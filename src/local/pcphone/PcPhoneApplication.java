package local.pcphone;

import android.app.Application;

public class PcPhoneApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        if (MeshService.inBuildProcess(this)) {
            return;
        }
        AppLog.open(this);
        JobAgenda.refresh(this, false, null);
    }
}
