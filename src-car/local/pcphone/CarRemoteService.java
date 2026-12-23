package local.pcphone;

import androidx.car.app.CarAppService;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.validation.HostValidator;

public final class CarRemoteService extends CarAppService {

    @Override
    public HostValidator createHostValidator() {
        return new HostValidator.Builder(getApplicationContext())
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build();
    }

    @Override
    public Session onCreateSession(SessionInfo sessionInfo) {
        return new CarRemoteSession();
    }
}
