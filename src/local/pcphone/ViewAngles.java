package local.pcphone;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The angle each picture of a 3D figure was taken from. Azimuth: degrees around the figure, 0 the side the first
// picture shows, positive with the camera moved counterclockwise seen from above (90 the subject's left, 180 its back,
// 270 its right). Elevation: degrees above the figure's eye line (positive: camera above looking down). A file name
// with view-DDD gives the azimuth, view-DDD-eEE or view-DDD-e-EE the elevation too; other pictures are spread evenly
// around in pick order, level. The angle sheet steps the azimuth by 15 degrees and the elevation through fixed choices.
final class ViewAngles {

    static final double AZIMUTH_STEP = 15;
    static final double[] ELEVATIONS = {-30, -15, 0, 15, 30, 45, 60};
    static final double MAX_ELEVATION = 90;
    private static final Pattern NAME = Pattern.compile("(?:^|[^a-z0-9])view-(\\d{1,3})(?![0-9])(?:-e([+-]?\\d{1,2})(?![0-9]))?",
        Pattern.CASE_INSENSITIVE);

    private ViewAngles() {
    }

    // {azimuth, elevation} from a file name, else null.
    static double[] fromName(String name) {
        if (name == null) {
            return null;
        }
        Matcher match = NAME.matcher(name);
        if (!match.find()) {
            return null;
        }
        double azimuth = wrap(Integer.parseInt(match.group(1)));
        double elevation = match.group(2) == null ? 0 : clampElevation(Integer.parseInt(match.group(2).replace("+", "")));
        return new double[] {azimuth, elevation};
    }

    // Per picture {azimuth, elevation}: from its name when it has one, else index * 360 / count, level.
    static double[][] assign(List<String> names) {
        int count = names.size();
        double[][] angles = new double[count][];
        for (int i = 0; i < count; i++) {
            double[] named = fromName(names.get(i));
            angles[i] = named != null ? named : new double[] {spread(i, count), 0};
        }
        return angles;
    }

    static double spread(int index, int count) {
        return count <= 0 ? 0 : wrap(index * 360.0 / count);
    }

    // The next multiple of AZIMUTH_STEP in the direction (+1 or -1), around the circle.
    static double stepAzimuth(double azimuth, int direction) {
        double steps = wrap(azimuth) / AZIMUTH_STEP;
        double next = direction > 0 ? Math.floor(steps + 1e-9) + 1 : Math.ceil(steps - 1e-9) - 1;
        return wrap(next * AZIMUTH_STEP);
    }

    // The next of ELEVATIONS in the direction (+1 or -1) from the nearest choice; stays at the ends.
    static double stepElevation(double elevation, int direction) {
        int nearest = 0;
        for (int i = 1; i < ELEVATIONS.length; i++) {
            if (Math.abs(ELEVATIONS[i] - elevation) < Math.abs(ELEVATIONS[nearest] - elevation)) {
                nearest = i;
            }
        }
        boolean onChoice = Math.abs(ELEVATIONS[nearest] - elevation) < 1e-9;
        int next = onChoice ? nearest + Integer.signum(direction)
            : direction > 0 ? (ELEVATIONS[nearest] > elevation ? nearest : nearest + 1)
            : (ELEVATIONS[nearest] < elevation ? nearest : nearest - 1);
        return ELEVATIONS[Math.max(0, Math.min(ELEVATIONS.length - 1, next))];
    }

    static double wrap(double degrees) {
        double wrapped = ((degrees % 360) + 360) % 360;
        return wrapped >= 360 - 1e-9 ? 0 : wrapped;
    }

    static double clampElevation(double degrees) {
        return Math.max(-MAX_ELEVATION, Math.min(MAX_ELEVATION, degrees));
    }

    static String azimuthLabel(double azimuth) {
        return String.format(Locale.ROOT, "%03d\u00b0", Math.round(wrap(azimuth)) % 360);
    }

    static String elevationLabel(double elevation) {
        long rounded = Math.round(elevation);
        return (rounded > 0 ? "+" : "") + rounded + "\u00b0";
    }
}
