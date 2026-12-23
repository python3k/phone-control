package local.pcphone;

enum RemoteLayout {
    UNFOLDED,
    FOLDED,
    ENLARGED;

    boolean showsSettings() {
        return this == UNFOLDED;
    }

    boolean labelsButtons() {
        return this == UNFOLDED;
    }

    boolean canFold() {
        return this == UNFOLDED;
    }

    boolean canUnfold() {
        return this == FOLDED;
    }

    boolean canEnlarge() {
        return this != ENLARGED;
    }
}
