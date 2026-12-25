package local.pcphone;

// Where the phone was when it saw something. Null everywhere for now: the app has no location permission yet. A later
// placement (GPS while walking or riding, then ARCore) uses it to decide which known objects to place.
final class GeoFix {

    final double latitude;
    final double longitude;
    final double altitudeM;
    final float accuracyM;

    GeoFix(double latitude, double longitude, double altitudeM, float accuracyM) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeM = altitudeM;
        this.accuracyM = accuracyM;
    }
}
