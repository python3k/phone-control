package local.pcphone;

// 4:3 like the panes so 0..1 points match; above 1440x1080 a third stream leaves the combinations every camera guarantees.
final class PreviewFrameSize {

    static final int WANTED_WIDTH = 1280;
    static final int MAX_WIDTH = 1440;

    private PreviewFrameSize() {
    }

    static int[] choose(int[][] sizes) {
        int[] bestUpTo = null;
        int[] smallestAbove = null;
        for (int[] size : sizes) {
            if (!fourByThree(size)) {
                continue;
            }
            if (size[0] <= WANTED_WIDTH) {
                if (bestUpTo == null || size[0] > bestUpTo[0]) {
                    bestUpTo = size;
                }
            } else if (size[0] <= MAX_WIDTH && (smallestAbove == null || size[0] < smallestAbove[0])) {
                smallestAbove = size;
            }
        }
        return bestUpTo != null ? bestUpTo : smallestAbove;
    }

    static boolean fourByThree(int[] size) {
        return size[0] * 3 == size[1] * 4;
    }

    static int[] upright(int[] sensorSize, int rotationDegrees) {
        return rotationDegrees % 180 == 0 ? new int[] {sensorSize[0], sensorSize[1]} : new int[] {sensorSize[1], sensorSize[0]};
    }
}
