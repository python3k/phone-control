package local.pcphone;

import android.app.Application;

public class PcPhoneApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.open(this);
        JobAgenda.refresh(this, false, null);
    }
}
