package local.pcphone;

import android.content.Intent;

import androidx.car.app.Screen;
import androidx.car.app.Session;

final class CarRemoteSession extends Session {

    @Override
    public Screen onCreateScreen(Intent intent) {
        AppLog.info("car screen opened");
        return new CarRemoteScreen(getCarContext(), RemoteLayout.UNFOLDED, new CarGlyphs(getCarContext()));
    }
}
