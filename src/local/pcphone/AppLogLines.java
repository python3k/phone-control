package local.pcphone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

final class AppLogLines {

    private final int capacity;
    private final Deque<String> lines = new ArrayDeque<>();
    private long newest;

    AppLogLines(int capacity) {
        this.capacity = capacity;
    }

    synchronized void add(String line) {
        lines.addLast(line);
        newest++;
        if (lines.size() > capacity) {
            lines.removeFirst();
        }
    }

    synchronized Batch after(long number) {
        long known = number > newest ? 0 : number;
        long skip = lines.size() - (newest - known);
        List<String> wanted = new ArrayList<>();
        for (String line : lines) {
            if (skip > 0) {
                skip--;
            } else {
                wanted.add(line);
            }
        }
        return new Batch(newest, wanted);
    }

    static final class Batch {

        final long newest;
        final List<String> lines;

        Batch(long newest, List<String> lines) {
            this.newest = newest;
            this.lines = lines;
        }
    }
}
