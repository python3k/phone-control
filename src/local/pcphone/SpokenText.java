package local.pcphone;

// What the voice says for a rich message when the AI sent no spoken explanation: the words without markup, never a
// table or code read out (a short pointer to the chat instead). The intended spoken text is the AI's own explanation.
final class SpokenText {

    private SpokenText() {
    }

    static String of(String markdown) {
        StringBuilder out = new StringBuilder();
        boolean pointedToChat = false;
        for (Markdown.Block block : Markdown.blocks(markdown)) {
            if (block.kind == Markdown.Kind.TABLE || block.kind == Markdown.Kind.CODE || block.kind == Markdown.Kind.CHART
                || block.kind == Markdown.Kind.IMAGE || block.kind == Markdown.Kind.VIEWS) {
                if (!pointedToChat) {
                    sentence(out, "Details are in the chat.");
                    pointedToChat = true;
                }
                continue;
            }
            sentence(out, Markdown.plain(block.text).replace('\n', ' '));
        }
        return out.toString().trim();
    }

    private static void sentence(StringBuilder out, String text) {
        String clean = text.trim();
        if (clean.isEmpty()) {
            return;
        }
        if (out.length() > 0) {
            out.append(' ');
        }
        out.append(clean);
        char last = clean.charAt(clean.length() - 1);
        if (last != '.' && last != '!' && last != '?' && last != ':') {
            out.append('.');
        }
    }
}
