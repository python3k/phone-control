package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class KeyboardFoldCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        paneSizeFollowsThePage();
        keyboardSeenWithoutInsets();
        buttonGapsFitThePane();
        keyboardIsWatchedByInsets();
        paneFoldsAsLayout();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void paneSizeFollowsThePage() {
        expect("half the page", 1000, PaneFoldRule.expandedHeight(2000));
        expect("half of a split-screen page", 450, PaneFoldRule.expandedHeight(900));
        expect("no page yet, no pane", 0, PaneFoldRule.expandedHeight(0));
        expect("half the page plus the freed header band", 1055, PaneFoldRule.expandedHeight(2000, 55));
        expect("no page yet, no pane, freed band or not", 0, PaneFoldRule.expandedHeight(0, 55));
        expect("nothing freed: half the page", 1000, PaneFoldRule.expandedHeight(2000, 0));
        expect("folded is zero", 0, PaneFoldRule.shownHeight(1000, 0f));
        expect("open is the full half", 1000, PaneFoldRule.shownHeight(1000, 1f));
        expect("half way through the fold", 500, PaneFoldRule.shownHeight(1000, 0.5f));
        expect("never negative", 0, PaneFoldRule.shownHeight(1000, -0.2f));
        expect("never larger than open", 1000, PaneFoldRule.shownHeight(1000, 1.3f));
    }

    private static void keyboardSeenWithoutInsets() {
        expect("a keyboard covering 40 percent", true, PaneFoldRule.keyboardByVisibleFrame(2400, 1440));
        expect("only the navigation bar hidden", false, PaneFoldRule.keyboardByVisibleFrame(2400, 2270));
        expect("no window yet", false, PaneFoldRule.keyboardByVisibleFrame(0, 0));
    }

    private static void buttonGapsFitThePane() {
        expect("a tall pane keeps the widest gap", 36, PaneFoldRule.buttonGap(1200, 5, 132, 36));
        expect("a short pane shrinks the gaps", 10, PaneFoldRule.buttonGap(720, 5, 132, 36));
        expect("a folded pane has no gap", 0, PaneFoldRule.buttonGap(0, 5, 132, 36));
        expect("a tall pane: one column", 7, PaneFoldRule.rows(1300, 7, 115, 10));
        expect("one column", 1, PaneFoldRule.columns(7, 7));
        expect("a landscape pane: four rows", 4, PaneFoldRule.rows(520, 7, 115, 10));
        expect("seven buttons in four rows: two columns", 2, PaneFoldRule.columns(7, 4));
        expect("never zero rows", 1, PaneFoldRule.rows(0, 7, 115, 10));
    }

    private static void keyboardIsWatchedByInsets() {
        String watch = read("src/local/pcphone/KeyboardWatch.java");
        expect("insets listener on the root", true, watch.contains("root.setOnApplyWindowInsetsListener("));
        expect("default inset handling kept", true, watch.contains("return view.onApplyWindowInsets(insets);"));
        expect("API 30 reads the keyboard from the insets", true,
            watch.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.R") && watch.contains("insets.isVisible(WindowInsets.Type.ime())"));
        expect("older APIs compare the visible frame", true, watch.contains("getWindowVisibleDisplayFrame("));
        expect("a resize is also checked", true, watch.contains("addOnLayoutChangeListener("));
    }

    private static void paneFoldsAsLayout() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("no fixed display height", false, page.contains("heightPixels"));
        expect("the page watches the keyboard", true, page.contains("KeyboardWatch.attach(root, this::keyboardShown);"));
        expect("the pane is the page's folding pane", true, page.contains("page.addFoldingPane(cameraPane(), this::placePaneButtons);"));
        expect("the keyboard folds the pane", true, page.contains("page.fold(shown, "));
        expect("the newest messages stay in view", true, page.contains("keepLatestInView();"));
        String keyboard = body(page, "private void keyboardShown(");
        expect("folding leaves the camera running", false, keyboard.contains("showCameraPane(") || keyboard.contains("setVisibility("));
        String folding = read("src/local/pcphone/FoldingPage.java");
        expect("the height is set while measuring", true, folding.contains("pane.getLayoutParams().height = PaneFoldRule.shownHeight(expanded, paneShown);"));
        expect("measured from the page itself", true, folding.contains("PaneFoldRule.expandedHeight(MeasureSpec.getSize(heightMeasureSpec), headerFreed)"));
        String header = read("src/local/pcphone/ConversationActivity.java");
        expect("header top padding 8 dp", true, header.contains("bar.setPadding(dp(16), dp(HEADER_TOP_DP), dp(16), dp(12));")
            && header.contains("HEADER_TOP_DP = 8;") && header.contains("OLD_HEADER_TOP_DP = 28;"));
        expect("the pane takes the freed 20 dp, so its bottom stays", true, header.contains("page.headerFreed(dp(OLD_HEADER_TOP_DP - HEADER_TOP_DP));"));
        expect("full screen keeps its own size", true, body(folding, "protected void onMeasure(").indexOf("if (pane != null && paneFills) {")
            < body(folding, "protected void onMeasure(").indexOf("headerFreed)"));
        expect("a short fold", 150L, FoldingPage.FOLD_MS);
        expect("button gaps are not shrunk by the folded size", true, folding.contains("if (!folded && expanded != expandedHeight)"));
        String drawing = read("src/local/pcphone/PictureFit.java");
        expect("a zero-size pane draws nothing", true, drawing.contains("if (roomWidth <= 0 || roomHeight <= 0"));
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
