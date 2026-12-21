package local.pcphone;

import java.io.File;
import java.util.Locale;

interface SpeechSynthesizer {

    interface Listener {
        void done(String utteranceId);

        void failed(String utteranceId);
    }

    boolean ready();

    void useLanguage(Locale language);

    void useAudioUsage(int usage);

    void speak(String text, String utteranceId);

    boolean synthesizeToFile(String text, File file, String utteranceId);

    void stop();

    void shutdown();
}
