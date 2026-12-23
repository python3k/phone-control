package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// A chart sent in a message as a fenced block whose first line names the kind and the title, then one point per line:
//   ```chart
//   line: TSM, last 10 sessions (USD)      (or "bars: ...")
//   Dec 10: 352
//   Dec 11: 349.5
//   ```
// The AI picks line (a trend over time) or bars (comparing items). Anything that does not parse is shown as code.
final class ChartSpec {

    enum Kind { LINE, BARS }

    static final int MAX_POINTS = 60;

    final Kind kind;
    final String title;
    final List<String> labels;
    final List<Float> values;

    private ChartSpec(Kind kind, String title, List<String> labels, List<Float> values) {
        this.kind = kind;
        this.title = title;
        this.labels = labels;
        this.values = values;
    }

    static ChartSpec parse(String text) {
        String[] lines = text.trim().split("\n");
        if (lines.length < 2) {
            return null;
        }
        String head = lines[0].trim();
        int colon = head.indexOf(':');
        String name = (colon < 0 ? head : head.substring(0, colon)).trim().toLowerCase(Locale.ROOT);
        Kind kind = name.equals("line") ? Kind.LINE : name.equals("bars") || name.equals("bar") ? Kind.BARS : null;
        if (kind == null) {
            return null;
        }
        String title = colon < 0 ? "" : head.substring(colon + 1).trim();
        List<String> labels = new ArrayList<>();
        List<Float> values = new ArrayList<>();
        for (int index = 1; index < lines.length; index++) {
            String line = lines[index].trim();
            if (line.isEmpty()) {
                continue;
            }
            int split = line.lastIndexOf(':');
            if (split < 0) {
                return null;
            }
            try {
                float value = Float.parseFloat(line.substring(split + 1).trim().replace(",", ""));
                if (Float.isNaN(value) || Float.isInfinite(value)) {
                    return null;
                }
                labels.add(line.substring(0, split).trim());
                values.add(value);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        int needed = kind == Kind.LINE ? 2 : 1;
        if (values.size() < needed || values.size() > MAX_POINTS) {
            return null;
        }
        return new ChartSpec(kind, title, labels, values);
    }
}
