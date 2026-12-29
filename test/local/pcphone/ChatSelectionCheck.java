package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

public final class ChatSelectionCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        selectAllAndDeselect();
        threadsFollowTheirFirstMessage();
        deletedAreNeverSelected();
        redrawsKeepTheSelectionHonest();
        labels();
        pageWiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void selectAllAndDeselect() {
        SessionDirectory directory = oneSession();
        long first = directory.addMessage("a", SessionDirectory.FROM_USER, "one", true, 1, false, 1000);
        long second = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "two", false, -1, true, 2000);
        long third = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "three", false, -1, true, 3000);
        List<SessionDirectory.Message> messages = messages(directory);
        ChatSelection selection = new ChatSelection();
        expect("off at the start", false, selection.on());
        selection.toggle(messages.get(0), messages);
        expect("a tap outside selection mode selects nothing", 0, selection.count());
        selection.selectAll(messages);
        expect("select all turns the mode on", true, selection.on());
        expect("every message is selected", 3, selection.count());
        expect("all are selected", true, selection.allOf(messages));
        selection.toggle(byId(messages, second), messages);
        expect("a tap deselects", false, selection.selected(second));
        expect("the count follows", 2, selection.count());
        expect("no longer all", false, selection.allOf(messages));
        selection.toggle(byId(messages, second), messages);
        expect("a second tap selects again", true, selection.selected(second));
        selection.toggle(byId(messages, first), messages);
        expect("the ids for the delete are oldest first", Arrays.asList(second, third), list(selection.ids()));
        selection.clear();
        expect("deselect all keeps the mode", true, selection.on());
        expect("and selects nothing", 0, selection.count());
        expect("nothing selected is not all", false, selection.allOf(messages));
        selection.selectAll(messages);
        selection.leave();
        expect("leaving ends the mode", false, selection.on());
        expect("and forgets the selection", 0, selection.count());
    }

    private static void threadsFollowTheirFirstMessage() {
        SessionDirectory directory = oneSession();
        long parent = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "parent", false, -1, true, 1000);
        long reply = directory.addMessage("a", SessionDirectory.FROM_USER, "reply", true, 2, false, false, parent, 2000);
        long answer = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "answer", false, -1, true, false, parent, 3000);
        long other = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "other", false, -1, true, 4000);
        List<SessionDirectory.Message> messages = messages(directory);
        ChatSelection selection = new ChatSelection();
        selection.selectAll(messages);
        expect("select all includes thread replies", 4, selection.count());
        selection.toggle(byId(messages, parent), messages);
        expect("deselecting the first message keeps its thread too", 1, selection.count());
        expect("the reply is kept", false, selection.selected(reply));
        expect("the other message stays selected", true, selection.selected(other));
        selection.toggle(byId(messages, answer), messages);
        expect("a reply toggles on its own", true, selection.selected(answer));
        expect("without its first message", false, selection.selected(parent));
        selection.toggle(byId(messages, parent), messages);
        expect("selecting the first message takes its whole thread", true, selection.selected(parent) && selection.selected(reply) && selection.selected(answer));
        selection.toggle(byId(messages, reply), messages);
        expect("deselecting one reply leaves its first message", true, selection.selected(parent) && !selection.selected(reply));
    }

    private static void deletedAreNeverSelected() {
        SessionDirectory directory = oneSession();
        long gone = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "gone", false, -1, true, 1000);
        long kept = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "kept", false, -1, true, 2000);
        long goneReply = directory.addMessage("a", SessionDirectory.FROM_USER, "r", true, 3, false, false, kept, 3000);
        directory.deleteByUser("a", gone, 4000);
        directory.deleteByUser("a", goneReply, 4000);
        List<SessionDirectory.Message> messages = messages(directory);
        ChatSelection selection = new ChatSelection();
        selection.selectAll(messages);
        expect("an already deleted message is not selected", false, selection.selected(gone));
        expect("only the live message counts", 1, selection.count());
        expect("all live ones count as all", true, selection.allOf(messages));
        selection.toggle(byId(messages, gone), messages);
        expect("a tap on a deleted message does nothing", false, selection.selected(gone));
        selection.toggle(byId(messages, kept), messages);
        selection.toggle(byId(messages, kept), messages);
        expect("its deleted reply is not taken along", false, selection.selected(goneReply));
        SessionDirectory empty = oneSession();
        long only = empty.addMessage("a", SessionDirectory.FROM_CLAUDE, "x", false, -1, true, 1000);
        empty.deleteByUser("a", only, 2000);
        ChatSelection none = new ChatSelection();
        none.selectAll(messages(empty));
        expect("a chat of deleted messages selects nothing", 0, none.count());
        expect("and is not all selected", false, none.allOf(messages(empty)));
    }

    private static void redrawsKeepTheSelectionHonest() {
        SessionDirectory directory = oneSession();
        long first = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "one", false, -1, true, 1000);
        long second = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "two", false, -1, true, 2000);
        ChatSelection selection = new ChatSelection();
        selection.selectAll(messages(directory));
        long later = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "later", false, -1, true, 3000);
        directory.deleteByUser("a", first, 4000);
        selection.keepOnly(messages(directory));
        expect("a message deleted meanwhile drops out", false, selection.selected(first));
        expect("one that arrived after select all is not selected", false, selection.selected(later));
        expect("the rest stays", true, selection.selected(second));
        expect("the count follows", 1, selection.count());
    }

    private static void labels() {
        expect("the count label", "57 selected", ChatSelection.countLabel(57));
        expect("the question names the exact count", "Delete 57 messages?", ChatSelection.question(57));
        expect("one message is singular", "Delete 1 message?", ChatSelection.question(1));
    }

    private static void pageWiring() {
        String page = source("src/local/pcphone/ConversationActivity.java");
        String service = source("src/local/pcphone/VoiceService.java");
        expect("the bulk delete is sent from one place in the page", 1, count(page, "VoiceService.ACTION_DELETE_MESSAGES"));
        int dialog = page.indexOf("private void confirmDeleteSelected()");
        int dialogEnd = page.indexOf("private View scrollToBottomButton()", dialog);
        String confirm = dialog < 0 || dialogEnd < 0 ? "" : page.substring(dialog, dialogEnd);
        expect("the dialog asks with the exact count", true, confirm.contains(".setTitle(ChatSelection.question(count))"));
        expect("the delete runs only from the dialog's Delete", true, confirm.contains(".setPositiveButton(\"Delete\"")
            && confirm.indexOf("deleteMessages(ids)") > confirm.indexOf(".setPositiveButton(\"Delete\""));
        expect("the page calls the bulk delete once", 2, count(page, "deleteMessages("));
        expect("Cancel deletes nothing", true, confirm.contains(".setNegativeButton(\"Cancel\", null)"));
        String back = page.substring(page.indexOf("public void onBackPressed()"), page.indexOf("private void saveDraftsSoon()"));
        expect("back leaves selection mode", true, back.contains("if (selection.on()) {\n            leaveSelection();"));
        String leave = page.substring(page.indexOf("private void leaveSelection()"), page.indexOf("private void showSelectionMarks()"));
        expect("leaving deletes nothing", false, leave.contains("delete"));
        expect("the close button only leaves", true, page.contains("\"Leave selection, delete nothing\", 0, view -> leaveSelection())"));
        expect("the trash is hidden until something is selected", true,
            page.contains("trashButton.setVisibility(selection.on() && selection.count() > 0 ? View.VISIBLE : View.GONE);"));
        expect("the single delete keeps its user-only comment", true,
            page.contains("// Only the user's tap gets here; the service takes it as an intent, never as a protocol command.\n    private void deleteMessage("));
        expect("the bubble actions stay outside selection mode", 2, count(page, "if (!message.deleted() && !selection.on()) {"));
        expect("the service reads the bulk ids only behind its action", 1, count(service, "getLongArrayExtra(EXTRA_MESSAGE_IDS)"));
        expect("the bulk action is handled in one place, beside the single delete", 2, count(service, "ACTION_DELETE_MESSAGES.equals(action)"));
    }

    private static SessionDirectory oneSession() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("a", "first", true, 0);
        return directory;
    }

    private static List<SessionDirectory.Message> messages(SessionDirectory directory) {
        for (SessionDirectory.Session session : directory.newestFirst(0)) {
            if (session.id.equals("a")) {
                return session.messages;
            }
        }
        throw new IllegalStateException("no session a");
    }

    private static SessionDirectory.Message byId(List<SessionDirectory.Message> messages, long id) {
        for (SessionDirectory.Message message : messages) {
            if (message.id == id) {
                return message;
            }
        }
        throw new IllegalStateException("no message " + id);
    }

    private static List<Long> list(long[] ids) {
        Long[] boxed = new Long[ids.length];
        for (int i = 0; i < ids.length; i++) {
            boxed[i] = ids[i];
        }
        return Arrays.asList(boxed);
    }

    private static String source(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            failures++;
            System.out.println("FAILED cannot read " + path + " (run from the repository root): " + e.getMessage());
            return "";
        }
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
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
