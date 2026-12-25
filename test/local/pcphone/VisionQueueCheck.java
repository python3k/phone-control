package local.pcphone;

import java.util.Arrays;
import java.util.List;

public final class VisionQueueCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        firstInFirstOut();
        oneInFlight();
        capDropsOldestIntervalFirst();
        manualPhotoNeverDropped();
        drainsWithoutNewPictures();
        timeoutOffersOnceThenDrops();
        givenBackWhenTheHostLeaves();
        listenConnectionReceives();
        clearing();
        heldPhotoRule();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static VisionItem item(long id, VisionKind kind) {
        return new VisionItem(id, kind, null, 0);
    }

    private static void firstInFirstOut() {
        VisionQueue queue = new VisionQueue(20, 1000);
        queue.offer(item(1, VisionKind.INTERVAL));
        queue.offer(item(2, VisionKind.SNAPSHOT));
        queue.offer(item(3, VisionKind.INTERVAL));
        expect("waiting in arrival order, a manual photo at the back", Arrays.asList(1L, 2L, 3L), queue.waitingIds());
        expect("first out is the oldest", 1L, queue.handOut(0).id);
        queue.finish(1);
        expect("then the photo", 2L, queue.handOut(0).id);
        queue.finish(2);
        expect("then the next interval picture", 3L, queue.handOut(0).id);
    }

    private static void oneInFlight() {
        VisionQueue queue = new VisionQueue(20, 1000);
        queue.offer(item(1, VisionKind.INTERVAL));
        queue.offer(item(2, VisionKind.INTERVAL));
        expect("hands out one", 1L, queue.handOut(0).id);
        expect("nothing more while one is in flight", null, queue.handOut(0));
        expect("busy while in flight", true, queue.busy());
        expect("an answer for another id is refused", false, queue.finish(2));
        expect("the answer for the item in flight is taken", true, queue.finish(1));
        expect("the next one after the answer", 2L, queue.handOut(0).id);
    }

    private static void capDropsOldestIntervalFirst() {
        VisionQueue queue = new VisionQueue(3, 1000);
        queue.offer(item(1, VisionKind.SNAPSHOT));
        queue.offer(item(2, VisionKind.INTERVAL));
        queue.offer(item(3, VisionKind.INTERVAL));
        List<VisionItem> dropped = queue.offer(item(4, VisionKind.INTERVAL));
        expect("over the cap one item goes", 1, dropped.size());
        expect("the oldest interval picture goes, not the older snapshot", 2L, dropped.get(0).id);
        expect("what is left", Arrays.asList(1L, 3L, 4L), queue.waitingIds());
        expect("drops are counted", 1, queue.droppedCount());
    }

    private static void manualPhotoNeverDropped() {
        VisionQueue queue = new VisionQueue(2, 1000);
        queue.offer(item(1, VisionKind.SNAPSHOT));
        queue.offer(item(2, VisionKind.SNAPSHOT));
        List<VisionItem> dropped = queue.offer(item(3, VisionKind.SNAPSHOT));
        expect("a manual photo over the cap is kept", 0, dropped.size());
        expect("three photos wait", 3, queue.waitingCount());
        List<VisionItem> interval = queue.offer(item(4, VisionKind.INTERVAL));
        expect("an interval picture with only photos waiting drops itself", 4L, interval.get(0).id);
        expect("translate items are never dropped either", false, VisionKind.TRANSLATE.droppable);
        expect("photos per kind", 3, queue.waitingOf(VisionKind.SNAPSHOT));
    }

    private static void drainsWithoutNewPictures() {
        VisionQueue queue = new VisionQueue(20, 1000);
        for (long id = 1; id <= 3; id++) {
            queue.offer(item(id, VisionKind.INTERVAL));
        }
        int answered = 0;
        for (VisionItem next = queue.handOut(0); next != null; next = queue.handOut(0)) {
            queue.finish(next.id);
            answered++;
        }
        expect("with continuous mode off (no new pictures) the queue still drains to the end", 3, answered);
        expect("empty afterwards", 0, queue.waitingCount());
    }

    private static void timeoutOffersOnceThenDrops() {
        VisionQueue queue = new VisionQueue(20, 1000);
        queue.offer(item(1, VisionKind.INTERVAL));
        queue.offer(item(2, VisionKind.INTERVAL));
        queue.handOut(0);
        expect("no expiry before the timeout", VisionQueue.Expiry.NONE, queue.expire(999));
        expect("first timeout: offered again", VisionQueue.Expiry.OFFERED_AGAIN, queue.expire(1000));
        expect("offered again at the front", 1L, queue.handOut(1000).id);
        expect("second timeout: dropped", VisionQueue.Expiry.DROPPED, queue.expire(2000));
        expect("then the next item", 2L, queue.handOut(2000).id);
        expect("the dropped item is counted", 1, queue.droppedCount());
        expect("a late answer for the dropped item is refused", false, queue.finish(1));
    }

    private static void givenBackWhenTheHostLeaves() {
        VisionQueue queue = new VisionQueue(20, 1000);
        queue.offer(item(1, VisionKind.SNAPSHOT));
        queue.handOut(0);
        expect("given back once", VisionQueue.Expiry.OFFERED_AGAIN, queue.giveBack());
        expect("waiting again", 1, queue.waitingCount());
    }

    // The newest listen connection of the selected session receives the items; when it closes, is replaced or the
    // selection moves, the item in flight goes back to the queue and the next receiver gets it.
    private static void listenConnectionReceives() {
        VisionListeners<String> listeners = new VisionListeners<>();
        VisionQueue queue = new VisionQueue(20, 1000);
        Object tabA = new Object();
        Object tabAAgain = new Object();
        Object tabB = new Object();
        expect("nobody listening: no receiver", false, listeners.present());
        expect("a listener of another session is not the receiver", false, listeners.opened(tabB, "b", "send b", "a"));
        expect("still no receiver", null, listeners.send());
        expect("the selected session's listener becomes the receiver", true, listeners.opened(tabA, "a", "send a", "a"));
        expect("items go to its connection", "send a", listeners.send());
        queue.offer(item(1, VisionKind.INTERVAL));
        expect("handed to the receiver", 1L, queue.handOut(0).id);
        expect("a reconnect of the same session takes over", true, listeners.opened(tabAAgain, "a", "send a2", "a"));
        expect("the held item goes back", VisionQueue.Expiry.OFFERED_AGAIN, giveBackIfChanged(true, queue));
        expect("the new connection gets it again", 1L, queue.handOut(0).id);
        expect("the newest connection receives", "send a2", listeners.send());
        expect("the old connection closing changes nothing", false, listeners.closed(tabA, "a"));
        expect("the item stays in flight", true, queue.busy());
        expect("selecting session b moves the receiver", true, listeners.choose("b"));
        expect("b's listener receives", "send b", listeners.send());
        expect("unchanged selection: no change", false, listeners.choose("b"));
        expect("b's listener closing leaves none", true, listeners.closed(tabB, "b"));
        expect("chip says no AI watching", false, listeners.present());
        VisionQueue second = new VisionQueue(20, 1000);
        second.offer(item(2, VisionKind.SNAPSHOT));
        second.handOut(0);
        expect("closing the receiver gives its item back", VisionQueue.Expiry.OFFERED_AGAIN, giveBackIfChanged(true, second));
        expect("waiting for the next listener", 1, second.waitingCount());
    }

    private static VisionQueue.Expiry giveBackIfChanged(boolean changed, VisionQueue queue) {
        return changed && queue.inFlight() != null ? queue.giveBack() : VisionQueue.Expiry.NONE;
    }

    private static void clearing() {
        VisionQueue queue = new VisionQueue(20, 1000);
        queue.offer(item(1, VisionKind.INTERVAL));
        queue.offer(item(2, VisionKind.INTERVAL));
        queue.handOut(0);
        expect("clear returns every held id", Arrays.asList(2L, 1L), queue.clear());
        expect("nothing in flight after clear", false, queue.busy());
    }

    private static void heldPhotoRule() {
        expect("a preview frame does not replace a fresh still", false, HeldPhotoRule.replaces(CameraSource.PHOTO, 10_000, CameraSource.PREVIEW));
        expect("it does once the still is a minute old", true, HeldPhotoRule.replaces(CameraSource.PHOTO, 60_000, CameraSource.PREVIEW));
        expect("a still always replaces", true, HeldPhotoRule.replaces(CameraSource.PHOTO, 1, CameraSource.PHOTO));
        expect("frames replace frames", true, HeldPhotoRule.replaces(CameraSource.PREVIEW, 1, CameraSource.PREVIEW));
        expect("anything fills an empty slot", true, HeldPhotoRule.replaces(null, 0, CameraSource.PREVIEW));
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
