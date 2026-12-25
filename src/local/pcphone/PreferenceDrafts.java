package local.pcphone;

import android.content.SharedPreferences;

final class PreferenceDrafts implements DraftStore.Storage {

    private final SharedPreferences preferences;

    PreferenceDrafts(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    @Override
    public String get(String key) {
        return preferences.getString(key, null);
    }

    @Override
    public void put(String key, String value) {
        preferences.edit().putString(key, value).apply();
    }

    @Override
    public void remove(String key) {
        if (preferences.contains(key)) {
            preferences.edit().remove(key).apply();
        }
    }

    @Override
    public Iterable<String> keys() {
        return preferences.getAll().keySet();
    }
}
