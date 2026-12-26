package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A small subset of GitLab Flavored Markdown for chat messages: headings, paragraphs, bullet and numbered lists,
// tables, fenced code blocks, images, sets of views (a fenced "views" block, see ViewSet) and, inside text, bold,
// italic, inline code and links. Anything else stays plain text. An image in a paragraph line splits it: the image
// becomes its own block between the text before and after.
final class Markdown {

    enum Kind { HEADING, PARAGRAPH, BULLET, NUMBERED, TABLE, CODE, CHART, IMAGE, VIEWS }

    static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\(\\s*([^)\\s]+)\\s*\\)");

    static final class Block {
        final Kind kind;
        final int level;
        final String text;
        final List<List<String>> rows;
        final String alt;

        Block(Kind kind, int level, String text, List<List<String>> rows) {
            this(kind, level, text, rows, "");
        }

        Block(Kind kind, int level, String text, List<List<String>> rows, String alt) {
            this.kind = kind;
            this.level = level;
            this.text = text;
            this.rows = rows;
            this.alt = alt;
        }
    }

    static final class Run {
        final String text;
        final boolean bold;
        final boolean italic;
        final boolean code;
        final String link;

        Run(String text, boolean bold, boolean italic, boolean code, String link) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.code = code;
            this.link = link;
        }
    }

    private Markdown() {
    }

    static List<Block> blocks(String source) {
        List<Block> blocks = new ArrayList<>();
        String[] lines = source.replace("\r\n", "\n").split("\n", -1);
        StringBuilder paragraph = new StringBuilder();
        int index = 0;
        while (index < lines.length) {
            String line = lines[index];
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                flush(paragraph, blocks);
                boolean chart = trimmed.substring(3).trim().equalsIgnoreCase("chart");
                boolean views = ViewSet.opens(trimmed);
                StringBuilder code = new StringBuilder();
                index++;
                while (index < lines.length && !lines[index].trim().startsWith("```")) {
                    if (code.length() > 0) {
                        code.append('\n');
                    }
                    code.append(lines[index]);
                    index++;
                }
                boolean drawable = chart && ChartSpec.parse(code.toString()) != null;
                boolean viewSet = views && ViewSet.parse(code.toString()) != null;
                blocks.add(new Block(drawable ? Kind.CHART : viewSet ? Kind.VIEWS : Kind.CODE, 0, code.toString(), null));
                index++;
                continue;
            }
            if (isTableRow(trimmed) && index + 1 < lines.length && isDivider(lines[index + 1].trim())) {
                flush(paragraph, blocks);
                List<List<String>> rows = new ArrayList<>();
                rows.add(cells(trimmed));
                index += 2;
                while (index < lines.length && isTableRow(lines[index].trim())) {
                    rows.add(cells(lines[index].trim()));
                    index++;
                }
                blocks.add(new Block(Kind.TABLE, 0, "", rows));
                continue;
            }
            int hashes = headingLevel(trimmed);
            if (hashes > 0) {
                flush(paragraph, blocks);
                blocks.add(new Block(Kind.HEADING, hashes, trimmed.substring(hashes).trim(), null));
            } else if (trimmed.matches("[-*+] .*")) {
                flush(paragraph, blocks);
                blocks.add(new Block(Kind.BULLET, indent(line), trimmed.substring(2).trim(), null));
            } else if (trimmed.matches("\\d{1,3}[.)] .*")) {
                flush(paragraph, blocks);
                int dot = trimmed.indexOf(' ');
                blocks.add(new Block(Kind.NUMBERED, Integer.parseInt(trimmed.substring(0, dot - 1)), trimmed.substring(dot + 1).trim(), null));
            } else if (trimmed.isEmpty()) {
                flush(paragraph, blocks);
            } else {
                addLine(trimmed, paragraph, blocks);
            }
            index++;
        }
        flush(paragraph, blocks);
        return blocks;
    }

    static List<Run> runs(String text) {
        List<Run> runs = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        boolean bold = false;
        boolean italic = false;
        int index = 0;
        while (index < text.length()) {
            char c = text.charAt(index);
            if (c == '\\' && index + 1 < text.length()) {
                plain.append(text.charAt(index + 1));
                index += 2;
                continue;
            }
            if (c == '`') {
                int end = text.indexOf('`', index + 1);
                if (end > index) {
                    add(runs, plain, bold, italic);
                    runs.add(new Run(text.substring(index + 1, end), bold, italic, true, null));
                    index = end + 1;
                    continue;
                }
            }
            if (c == '!' && index + 1 < text.length() && text.charAt(index + 1) == '[') {
                Matcher image = IMAGE.matcher(text);
                if (image.find(index) && image.start() == index) {
                    plain.append(image.group(1));
                    index = image.end();
                    continue;
                }
            }
            if (c == '[') {
                int close = text.indexOf("](", index);
                int end = close < 0 ? -1 : text.indexOf(')', close + 2);
                if (close > index && end > close) {
                    add(runs, plain, bold, italic);
                    runs.add(new Run(text.substring(index + 1, close), bold, italic, false, text.substring(close + 2, end)));
                    index = end + 1;
                    continue;
                }
            }
            if ((c == '*' || c == '_') && index + 1 < text.length() && text.charAt(index + 1) == c) {
                if (bold || text.indexOf("" + c + c, index + 2) > 0) {
                    add(runs, plain, bold, italic);
                    bold = !bold;
                    index += 2;
                    continue;
                }
            }
            if ((c == '*' || c == '_') && (italic || closesLater(text, index, c))) {
                add(runs, plain, bold, italic);
                italic = !italic;
                index++;
                continue;
            }
            plain.append(c);
            index++;
        }
        add(runs, plain, bold, italic);
        return runs;
    }

    static String plain(String text) {
        StringBuilder out = new StringBuilder();
        for (Run run : runs(text)) {
            out.append(run.text);
        }
        return out.toString();
    }

    static String plainText(String source) {
        StringBuilder out = new StringBuilder();
        for (Block block : blocks(source)) {
            if (block.kind == Kind.CHART || block.kind == Kind.IMAGE && block.alt.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            if (block.kind == Kind.TABLE) {
                for (List<String> row : block.rows) {
                    out.append(plain(String.join(" | ", row))).append('\n');
                }
            } else {
                out.append(block.kind == Kind.CODE ? block.text : block.kind == Kind.IMAGE ? block.alt
                    : block.kind == Kind.VIEWS ? ViewSet.parse(block.text).plainText() : plain(block.text));
            }
        }
        return out.toString().trim();
    }

    private static boolean closesLater(String text, int index, char c) {
        if (index + 1 >= text.length() || Character.isWhitespace(text.charAt(index + 1))) {
            return false;
        }
        if (c == '_' && index > 0 && Character.isLetterOrDigit(text.charAt(index - 1))) {
            return false;
        }
        int end = text.indexOf(c, index + 1);
        return end > index + 1 && !Character.isWhitespace(text.charAt(end - 1));
    }

    private static void add(List<Run> runs, StringBuilder plain, boolean bold, boolean italic) {
        if (plain.length() > 0) {
            runs.add(new Run(plain.toString(), bold, italic, false, null));
            plain.setLength(0);
        }
    }

    private static void addLine(String line, StringBuilder paragraph, List<Block> blocks) {
        Matcher image = IMAGE.matcher(line);
        int from = 0;
        while (image.find()) {
            if (insideInlineCode(line, image.start())) {
                continue;
            }
            appendText(line.substring(from, image.start()).trim(), paragraph);
            flush(paragraph, blocks);
            blocks.add(new Block(Kind.IMAGE, 0, image.group(2), null, image.group(1).trim()));
            from = image.end();
        }
        appendText(line.substring(from).trim(), paragraph);
    }

    // True when the position lies inside an inline code span (`...`) of the line: an image there is an example, not
    // a picture, and stays text.
    static boolean insideInlineCode(String line, int position) {
        boolean inside = false;
        for (int i = 0; i < position; i++) {
            if (line.charAt(i) == '`' && (inside || line.indexOf('`', i + 1) >= 0)) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static void appendText(String text, StringBuilder paragraph) {
        if (text.isEmpty()) {
            return;
        }
        if (paragraph.length() > 0) {
            paragraph.append('\n');
        }
        paragraph.append(text);
    }

    private static void flush(StringBuilder paragraph, List<Block> blocks) {
        if (paragraph.length() > 0) {
            blocks.add(new Block(Kind.PARAGRAPH, 0, paragraph.toString(), null));
            paragraph.setLength(0);
        }
    }

    private static int headingLevel(String line) {
        int count = 0;
        while (count < line.length() && line.charAt(count) == '#') {
            count++;
        }
        return count >= 1 && count <= 6 && line.length() > count && line.charAt(count) == ' ' ? count : 0;
    }

    private static int indent(String line) {
        int spaces = 0;
        while (spaces < line.length() && line.charAt(spaces) == ' ') {
            spaces++;
        }
        return spaces / 2;
    }

    private static boolean isTableRow(String line) {
        return line.startsWith("|") && line.length() > 1;
    }

    private static boolean isDivider(String line) {
        return isTableRow(line) && line.matches("\\|[\\s:|-]+\\|?") && line.contains("-");
    }

    private static List<String> cells(String line) {
        String inner = line.substring(1);
        if (inner.endsWith("|")) {
            inner = inner.substring(0, inner.length() - 1);
        }
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int index = 0; index < inner.length(); index++) {
            char c = inner.charAt(index);
            if (c == '\\' && index + 1 < inner.length() && inner.charAt(index + 1) == '|') {
                cell.append('|');
                index++;
            } else if (c == '|') {
                cells.add(cell.toString().trim());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().trim());
        return cells;
    }
}
