package local.pcphone;

import java.util.ArrayList;
import java.util.List;

// The shapes shown on one target. replace swaps the whole scene; add puts the shapes on top and replaces a shape with
// the same id. Every shape keeps its own start and end time (ttl 0: until cleared).
final class DrawScene {

    private List<DrawShape> shapes = new ArrayList<>();

    void apply(DrawRequest request, long nowMs) throws DrawRequest.Invalid {
        List<DrawShape> next = request.add ? live(nowMs) : new ArrayList<DrawShape>();
        for (DrawShape shape : request.shapes) {
            long ttl = request.ttlOf(shape);
            DrawShape timed = shape.timed(nowMs, request.fadeOf(shape), ttl == 0 ? Long.MAX_VALUE : nowMs + ttl);
            int same = indexOfId(next, shape.id);
            if (same >= 0) {
                next.set(same, timed);
            } else {
                next.add(timed);
            }
        }
        if (next.size() > DrawRequest.MAX_SHAPES) {
            throw new DrawRequest.Invalid("too many shapes on " + request.target.code + " (at most " + DrawRequest.MAX_SHAPES + "); clear or replace first");
        }
        shapes = next;
    }

    // Drops the shapes whose time is up and returns what is left.
    List<DrawShape> live(long nowMs) {
        List<DrawShape> kept = new ArrayList<>();
        for (DrawShape shape : shapes) {
            if (!shape.expiredAt(nowMs)) {
                kept.add(shape);
            }
        }
        shapes = kept;
        return new ArrayList<>(kept);
    }

    long nextExpiryMs() {
        long next = Long.MAX_VALUE;
        for (DrawShape shape : shapes) {
            next = Math.min(next, shape.expiresAtMs);
        }
        return next;
    }

    int size() {
        return shapes.size();
    }

    boolean isEmpty() {
        return shapes.isEmpty();
    }

    void clear() {
        shapes = new ArrayList<>();
    }

    private static int indexOfId(List<DrawShape> list, String id) {
        if (id == null) {
            return -1;
        }
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) {
                return i;
            }
        }
        return -1;
    }
}
