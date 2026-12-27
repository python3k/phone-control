package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Keeps one splat figure's drawing order fresh off the drawing thread: request() hands the latest sort axis
// (SplatLive.sortAxis) to one shared worker, which sorts (SplatLive.sortBackToFront) into the free one of two buffers;
// take() hands the newest finished order to the drawing thread, which keeps drawing the previous order until then.
// Only the latest request counts; a request along an axis close to the last one asked (SplatLive.sortStillGood) is
// skipped. The first order is sorted at once on the caller's thread (sortNow).
final class SplatSorter {

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "splat-sort");
        thread.setDaemon(true);
        return thread;
    });

    private final float[] positions;
    private final int count;
    private final int[] order;
    private final int[] counts = new int[SplatLive.SORT_BUCKETS + 1];
    private final IntBuffer[] buffers = new IntBuffer[2];
    private final boolean[] busy = new boolean[2];
    private final ArTiming timing;
    private double[] asked;
    private double[] wanted;
    private boolean running;
    private boolean closed;
    private int ready = -1;
    private volatile long lastNanos;

    SplatSorter(SplatCloud cloud, ArTiming timing) {
        this.positions = cloud.positions;
        this.count = cloud.count;
        this.order = new int[count];
        this.timing = timing;
        for (int i = 0; i < 2; i++) {
            buffers[i] = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        }
    }

    int count() {
        return count;
    }

    long lastNanos() {
        return lastNanos;
    }

    // The first order, sorted on this thread; give it back with done() after uploading.
    synchronized IntBuffer sortNow(double[] axis) {
        busy[0] = true;
        sortInto(0, axis);
        asked = axis;
        return buffers[0];
    }

    // Asks for an order along axis unless the last sorted (or waiting) one is close enough.
    synchronized void request(double[] axis) {
        if (closed || SplatLive.sortStillGood(asked, axis)) {
            return;
        }
        wanted = axis;
        asked = axis;
        if (!running) {
            running = true;
            WORKER.execute(this::work);
        }
    }

    // The newest finished order, or null when there is none since the last take; give it back with done().
    synchronized IntBuffer take() {
        if (ready < 0) {
            return null;
        }
        IntBuffer out = buffers[ready];
        ready = -1;
        return out;
    }

    synchronized void done(IntBuffer buffer) {
        for (int i = 0; i < 2; i++) {
            if (buffers[i] == buffer) {
                busy[i] = false;
            }
        }
    }

    synchronized void close() {
        closed = true;
        wanted = null;
    }

    private void work() {
        while (true) {
            double[] axis;
            int slot;
            synchronized (this) {
                slot = !busy[0] && ready != 0 ? 0 : !busy[1] && ready != 1 ? 1 : ready;
                if (closed || wanted == null || slot < 0) {
                    running = false;
                    return;
                }
                axis = wanted;
                wanted = null;
                if (slot == ready) {
                    ready = -1;
                }
                busy[slot] = true;
            }
            sortInto(slot, axis);
            synchronized (this) {
                busy[slot] = false;
                if (!closed) {
                    ready = slot;
                }
            }
        }
    }

    private void sortInto(int slot, double[] axis) {
        long started = System.nanoTime();
        SplatLive.sortBackToFront(positions, count, axis, order, counts);
        IntBuffer buffer = buffers[slot];
        buffer.clear();
        buffer.put(order, 0, count);
        buffer.flip();
        lastNanos = System.nanoTime() - started;
        if (timing != null) {
            timing.add(lastNanos);
        }
    }
}
