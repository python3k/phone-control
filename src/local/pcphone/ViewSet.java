package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A set of views of one figure from a fenced block with info string "views": one image per line in image syntax, the
// caption as its label, and an optional first line "title: TEXT". A caption is read forgivingly: an angle anywhere in it
// ("90°", "90˚", "90 deg", "side, 90°") places the view, and the words above or top make it a view from above, below or
// bottom one from below, also without an angle (then 0°). Views with an angle and neither word go around the ring. The
// ring comes first by angle, then the views from above, then from below; views with any other caption follow in the
// order listed. A block whose entry is a 3D file (chat-model:, see ChatModels)
// shows that figure instead.
final class ViewSet {

    static final String INFO = "views";
    static final int MAX_IMAGES = 48;
    static final int MAX_BYTES = 24 * 1024 * 1024;

    private static final Pattern TITLE = Pattern.compile("(?i)title:\\s*(.*)");
    private static final Pattern ANGLE = Pattern.compile("(?i)(-?\\d{1,4}(?:\\.\\d+)?)\\s*(?:°|º|˚|deg)");
    private static final Pattern FROM_ABOVE = Pattern.compile("(?i)\\b(?:above|top)\\b");
    private static final Pattern FROM_BELOW = Pattern.compile("(?i)\\b(?:below|bottom)\\b");
    private static final int RING = 0;
    private static final int ABOVE = 1;
    private static final int BELOW = 2;
    private static final int OTHER = 3;

    static final class Entry {
        final String source;
        final String label;
        final int group;
        final double angle;

        Entry(String source, String label, int group, double angle) {
            this.source = source;
            this.label = label;
            this.group = group;
            this.angle = angle;
        }
    }

    final String title;
    final List<Entry> views;

    private ViewSet(String title, List<Entry> views) {
        this.title = title;
        this.views = views;
    }

    static boolean opens(String fenceLine) {
        String trimmed = fenceLine.trim();
        return trimmed.startsWith("```") && trimmed.substring(3).trim().equalsIgnoreCase(INFO);
    }

    // Null when the block names no image.
    static ViewSet parse(String body) {
        String title = "";
        List<Entry> views = new ArrayList<>();
        boolean first = true;
        for (String line : body.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher titled = TITLE.matcher(trimmed);
            if (first && titled.matches()) {
                title = titled.group(1).trim();
                first = false;
                continue;
            }
            first = false;
            Matcher image = Markdown.IMAGE.matcher(trimmed);
            while (image.find()) {
                views.add(entry(image.group(2), image.group(1).trim()));
            }
        }
        if (views.isEmpty()) {
            return null;
        }
        List<Entry> ordered = new ArrayList<>(views);
        Collections.sort(ordered, (a, b) -> a.group != b.group ? Integer.compare(a.group, b.group)
            : a.group == OTHER ? 0 : Double.compare(a.angle, b.angle));
        return new ViewSet(title, Collections.unmodifiableList(ordered));
    }

    // The 3D file the set shows instead of pictures, or null when it holds pictures only.
    Entry model() {
        for (Entry view : views) {
            if (ChatModels.storedHash(view.source) != null) {
                return view;
            }
        }
        return null;
    }

    // The words for the plain-text fallback: the title, then the labels, or how many views there are.
    String plainText() {
        Entry model = model();
        if (model != null) {
            String words = model.label.isEmpty() ? "3D view" : "3D view: " + model.label;
            return title.isEmpty() ? words : title + "\n" + words;
        }
        List<String> labels = new ArrayList<>();
        for (Entry view : views) {
            if (!view.label.isEmpty()) {
                labels.add(view.label);
            }
        }
        String list = labels.size() == views.size() ? "Views: " + String.join(", ", labels) : views.size() + (views.size() == 1 ? " view" : " views");
        return title.isEmpty() ? list : title + "\n" + list;
    }

    static String position(int index, int count) {
        return (index + 1) + " / " + count;
    }

    // The views a bubble keeps decoded while view current is shown: it and its neighbours, wrapping around the set
    // like a walk around the figure. In ascending order, each once.
    static List<Integer> window(int current, int count) {
        List<Integer> keep = new ArrayList<>();
        if (count <= 0) {
            return keep;
        }
        int[] wanted = {current - 1, current, current + 1};
        for (int index : wanted) {
            int wrapped = Math.floorMod(index, count);
            if (!keep.contains(wrapped)) {
                keep.add(wrapped);
            }
        }
        Collections.sort(keep);
        return keep;
    }

    // Where the bubble starts: the view it showed before the chat was rebuilt or the set was edited, else the first.
    int indexOfSource(String source) {
        for (int i = 0; source != null && i < views.size(); i++) {
            if (views.get(i).source.equals(source)) {
                return i;
            }
        }
        return 0;
    }

    // The height a view was seen from: 1 from above, -1 from below, 0 around the ring (and views without an angle).
    static int level(Entry view) {
        return view.group == ABOVE ? 1 : view.group == BELOW ? -1 : 0;
    }

    // The views seen from one height, in set order (around the ring for angles).
    List<Integer> row(int level) {
        List<Integer> row = new ArrayList<>();
        for (int i = 0; i < views.size(); i++) {
            if (level(views.get(i)) == level) {
                row.add(i);
            }
        }
        return row;
    }

    // Turning sideways stays at the same height: the next or previous view of that row, wrapping around.
    int sideways(int current, int by) {
        List<Integer> row = row(level(views.get(current)));
        int at = row.indexOf(current);
        return row.isEmpty() || at < 0 ? current : row.get(Math.floorMod(at + by, row.size()));
    }

    // Turning up or down: by levels higher (+1 towards the views from above), to the view of that row nearest in angle.
    // A row the set lacks is passed over towards the current one; with none, the view stays.
    int vertical(int current, int by) {
        int level = level(views.get(current));
        int target = Math.max(-1, Math.min(1, level + by));
        while (target != level && row(target).isEmpty()) {
            target += target > level ? -1 : 1;
        }
        if (target == level) {
            return current;
        }
        double angle = views.get(current).angle;
        int nearest = current;
        double best = Double.MAX_VALUE;
        for (int index : row(target)) {
            double apart = Math.abs(views.get(index).angle - angle) % 360;
            apart = Math.min(apart, 360 - apart);
            if (apart < best) {
                best = apart;
                nearest = index;
            }
        }
        return nearest;
    }

    // Levels to go for a drag of dy pixels while the finger is down: dragging down goes up a level (the figure tips
    // towards the viewer, showing its top). stepHeight is the distance per level.
    static int levelSteps(float dy, float stepHeight) {
        if (stepHeight <= 0f) {
            return 0;
        }
        return (int) (dy / stepHeight);
    }

    // A zoom factor kept between the default size (1) and the most it may enlarge.
    static float clampZoom(float zoom, float most) {
        return Math.max(1f, Math.min(most, zoom));
    }

    // Views to turn for a drag of dx pixels while the finger is still down: dragging left turns forward. stepWidth is
    // the distance per view.
    static int scrubSteps(float dx, float stepWidth) {
        if (stepWidth <= 0f) {
            return 0;
        }
        return (int) (-dx / stepWidth);
    }

    // Distance per view so that one sweep across the picture turns once around the whole set, but never less than
    // minimum (a large set on a narrow screen would otherwise turn on a tremble).
    static float stepWidth(int width, int count, float minimum) {
        return count <= 0 ? 0f : Math.max(minimum, (float) width / count);
    }

    private static Entry entry(String source, String label) {
        Matcher angle = ANGLE.matcher(label);
        boolean angled = angle.find();
        boolean above = FROM_ABOVE.matcher(label).find();
        boolean below = FROM_BELOW.matcher(label).find();
        if (!angled && !above && !below) {
            return new Entry(source, label, OTHER, 0);
        }
        double degrees = angled ? Double.parseDouble(angle.group(1)) % 360 : 0;
        if (degrees < 0) {
            degrees += 360;
        }
        int group = above == below ? (angled ? RING : OTHER) : above ? ABOVE : BELOW;
        return new Entry(source, label, group, degrees);
    }
}
