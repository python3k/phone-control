package local.pcphone;

import android.graphics.Bitmap;

import java.io.IOException;

// One picture of a 3D figure with the direction it was taken from (ViewAngles: azimuth around the figure, elevation
// above its eye line). The picture is opened only when the builder needs it, so a builder can hold one at a time.
final class AngledPicture {

    interface Source {
        Bitmap open() throws IOException;
    }

    final Source source;
    final double azimuthDegrees;
    final double elevationDegrees;

    AngledPicture(Source source, double azimuthDegrees, double elevationDegrees) {
        this.source = source;
        this.azimuthDegrees = azimuthDegrees;
        this.elevationDegrees = elevationDegrees;
    }
}
