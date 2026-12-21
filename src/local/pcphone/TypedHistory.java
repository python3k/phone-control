package local.pcphone;

import java.util.ArrayList;
import java.util.List;

final class TypedHistory {

    private final List<String> entries = new ArrayList<>();
    private int position;
    private String draft = "";

    TypedHistory(List<String> oldestFirst) {
        for (String entry : oldestFirst) {
            if (entries.isEmpty() || !entries.get(entries.size() - 1).equals(entry)) {
                entries.add(entry);
            }
        }
        position = entries.size();
    }

    boolean browsing() {
        return position < entries.size();
    }

    String older(String current) {
        if (position == 0) {
            return null;
        }
        if (position == entries.size()) {
            draft = current;
        }
        position--;
        return entries.get(position);
    }

    String newer() {
        if (position >= entries.size()) {
            return null;
        }
        position++;
        return position == entries.size() ? draft : entries.get(position);
    }
}
