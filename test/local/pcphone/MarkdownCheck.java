package local.pcphone;

import java.util.List;

public final class MarkdownCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        List<Markdown.Block> blocks = Markdown.blocks("# Overnight moves\n\n**Mostly up**, led by semis.\nSecond line.\n\n"
            + "| Ticker | Change |\n|---|---:|\n| NVDA | +2.4% |\n| MSFT | -0.3% |\n\n1. Semis\n2. Software\n\n- CPI\n  - Fed\n\n"
            + "```\npcphone say --md \"x\"\n```\nSource: [IBKR](https://example.org), `14:05`.");
        expect("block count", 9, blocks.size());
        expect("heading", Markdown.Kind.HEADING, blocks.get(0).kind);
        expect("heading level", 1, blocks.get(0).level);
        expect("heading text", "Overnight moves", blocks.get(0).text);
        expect("paragraph keeps its lines", "**Mostly up**, led by semis.\nSecond line.", blocks.get(1).text);
        expect("table", Markdown.Kind.TABLE, blocks.get(2).kind);
        expect("table rows with header", 3, blocks.get(2).rows.size());
        expect("table cell", "+2.4%", blocks.get(2).rows.get(1).get(1));
        expect("numbered", Markdown.Kind.NUMBERED, blocks.get(3).kind);
        expect("number", 2, blocks.get(4).level);
        expect("bullet", Markdown.Kind.BULLET, blocks.get(5).kind);
        expect("nested bullet level", 1, blocks.get(6).level);
        expect("code", Markdown.Kind.CODE, blocks.get(7).kind);
        expect("code text", "pcphone say --md \"x\"", blocks.get(7).text);
        List<Markdown.Run> runs = Markdown.runs("**Mostly up**, *slightly* higher, `code` and [a link](https://x.org)");
        expect("bold run", true, runs.get(0).bold);
        expect("bold text", "Mostly up", runs.get(0).text);
        expect("italic run", true, runs.get(2).italic);
        expect("code run", true, runs.get(4).code);
        expect("link target", "https://x.org", runs.get(6).link);
        expect("plain strips markup", "Mostly up, slightly higher, code and a link", Markdown.plain("**Mostly up**, *slightly* higher, `code` and [a link](https://x.org)"));
        expect("plain text of a whole message", "Moves\nMostly up today.\nA | B\n1 | 2\n\nsemis\nx = 1",
            Markdown.plainText("# Moves\n\n**Mostly up** today.\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\n- *semis*\n\n```\nx = 1\n```"));
        expect("lone star stays", "5 * 3 = 15", Markdown.plain("5 * 3 = 15"));
        expect("snake_case stays", "use read_artifact here", Markdown.plain("use read_artifact here"));
        expect("unclosed bold stays", "a ** b", Markdown.plain("a ** b"));
        expect("escaped star", "*literal*", Markdown.plain("\\*literal\\*"));
        expect("pipe without divider is text", Markdown.Kind.PARAGRAPH, Markdown.blocks("| not a table |").get(0).kind);
        expect("escaped pipe in cell", "a|b", Markdown.blocks("| x |\n|---|\n| a\\|b |").get(0).rows.get(1).get(0));
        expect("unclosed fence keeps the code", "line", Markdown.blocks("```\nline").get(0).text);
        expect("empty source", 0, Markdown.blocks("").size());
        expect("spoken skips table and code", "Overnight moves. Mostly up, led by semis. Second line. Details are in the chat. Semis. Software. CPI. Fed. Source: IBKR, 14:05.",
            SpokenText.of("# Overnight moves\n\n**Mostly up**, led by semis.\nSecond line.\n\n| Ticker | Change |\n|---|---:|\n| NVDA | +2.4% |\n\n1. Semis\n2. Software\n\n- CPI\n  - Fed\n\n```\ncode\n```\nSource: [IBKR](https://example.org), `14:05`."));
        expect("spoken of plain text", "Hello there.", SpokenText.of("Hello there"));
        List<Markdown.Block> charts = Markdown.blocks("```chart\nline: TSM (USD)\nDec 10: 352\nDec 11: 1,349.5\n```\n```chart\nbars: Sales\nA: -2\n```\n```chart\npie: x\nA: 1\n```\n```chart\nline: one\nA: 1\n```\n```chart\nbars: bad\nA: lots\n```");
        expect("line chart block", Markdown.Kind.CHART, charts.get(0).kind);
        ChartSpec line = ChartSpec.parse(charts.get(0).text);
        expect("line kind", ChartSpec.Kind.LINE, line.kind);
        expect("chart title", "TSM (USD)", line.title);
        expect("chart label", "Dec 11", line.labels.get(1));
        expect("thousands comma", 1349.5f, line.values.get(1));
        expect("bars with a negative value", ChartSpec.Kind.BARS, ChartSpec.parse(charts.get(1).text).kind);
        expect("unknown chart kind falls back to code", Markdown.Kind.CODE, charts.get(2).kind);
        expect("line needs two points, else code", Markdown.Kind.CODE, charts.get(3).kind);
        expect("non-number falls back to code", Markdown.Kind.CODE, charts.get(4).kind);
        expect("label with a colon keeps it", "12:30", ChartSpec.parse("bars: t\n12:30: 5").labels.get(0));
        expect("spoken points to the chat for a chart", "Details are in the chat.", SpokenText.of("```chart\nbars: x\nA: 1\n```"));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (!wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted [" + wanted + "], got [" + actual + "]");
        }
    }
}
