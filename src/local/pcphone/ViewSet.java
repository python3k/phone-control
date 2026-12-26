package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A set of views of one figure from a fenced block with info string "views": one image per line in image syntax, the
// caption as its label, and an optional first line "title: TEXT". Views whose caption is an angle ("90°", "90 deg",
// "0° from above", "0° from below") are ordered around the ring first, then those from above, then from below; views
// with any other caption follow in the order listed.
final class ViewSet {

    static final String INFO = "views";
    static final int MAX_IMAGES = 48;
    static final int MAX_BYTES = 24 * 1024 * 1024;

    private static final Pattern TITLE = Pattern.compile("(?i)title:\\s*(.*)");
    private static final Pattern ANGLE = Pattern.compile(
        "(?i)(-?\\d{1,4}(?:\\.\\d+)?)\\s*(?:°|º|deg|degrees?)\\s*(?:from\\s+(above|below))?");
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

    // The words for the plain-text fallback: the title, then the labels, or how many views there are.
    String plainText() {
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

    boolean hasLevels() {
        for (Entry view : views) {
            if (level(view) != 0) {
                return true;
            }
        }
        return false;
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

    // Tilting by levels (positive: look from higher up). Back on the ring it returns to ringView (the ring view shown
    // before leaving it, or -1); at another height it takes the view whose angle is nearest the current one. Stays
    // when no view exists at that height.
    int tilt(int current, int levels, int ringView) {
        int target = Math.max(-1, Math.min(1, level(views.get(current)) + levels));
        if (target == level(views.get(current))) {
            return current;
        }
        if (target == 0 && ringView >= 0 && ringView < views.size() && level(views.get(ringView)) == 0) {
            return ringView;
        }
        List<Integer> row = row(target);
        if (row.isEmpty()) {
            return current;
        }
        double angle = views.get(current).angle;
        int best = row.get(0);
        double nearest = Double.MAX_VALUE;
        for (int index : row) {
            double apart = Math.abs(Math.floorMod((long) Math.round(views.get(index).angle - angle), 360L));
            apart = Math.min(apart, 360 - apart);
            if (!Double.isNaN(views.get(index).angle) && !Double.isNaN(angle) && apart < nearest) {
                nearest = apart;
                best = index;
            }
        }
        return best;
    }

    // Levels to tilt for a drag of dy pixels down (positive) with the given distance per level: dragging down looks
    // from above, like turning a held object towards you.
    static int tiltSteps(float dy, float levelHeight) {
        return levelHeight <= 0f ? 0 : (int) (dy / levelHeight);
    }

    // A zoom factor kept between the default size (1) and the most it may enlarge.
    static float clampZoom(float zoom, float most) {
        return Math.max(1f, Math.min(most, zoom));
    }

    // A sideways swipe of at least the given distance, more sideways than up or down: to the left shows the next
    // view (+1), to the right the previous one (-1); anything else turns nothing (0).
    static int swipeStep(float dx, float dy, float distance) {
        if (Math.abs(dx) < distance || Math.abs(dx) <= Math.abs(dy)) {
            return 0;
        }
        return dx < 0 ? 1 : -1;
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

    static int step(int current, int by, int count) {
        return count <= 0 ? 0 : Math.floorMod(current + by, count);
    }

    private static Entry entry(String source, String label) {
        Matcher angle = ANGLE.matcher(label);
        if (!angle.matches()) {
            return new Entry(source, label, OTHER, 0);
        }
        double degrees = Double.parseDouble(angle.group(1)) % 360;
        if (degrees < 0) {
            degrees += 360;
        }
        String from = angle.group(2) == null ? "" : angle.group(2).toLowerCase(Locale.ROOT);
        return new Entry(source, label, from.equals("above") ? ABOVE : from.equals("below") ? BELOW : RING, degrees);
    }
}
