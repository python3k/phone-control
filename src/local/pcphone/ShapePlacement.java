package local.pcphone;

// Where a shape lands in view pixels on a fitted surface: left, top, right, bottom for rect, ellipse and circle;
// x1, y1, x2, y2 for a line; x, y for text. Pixel shapes (screen only) keep their numbers as they are.
final class ShapePlacement {

    private ShapePlacement() {
    }

    static float[] on(DrawShape shape, PictureFit fit) {
        float[] n = shape.numbers;
        if (shape.pixels) {
            switch (shape.kind) {
                case RECT:
                case ELLIPSE: return new float[] {n[0], n[1], n[0] + n[2], n[1] + n[3]};
                case CIRCLE: return new float[] {n[0] - n[2], n[1] - n[2], n[0] + n[2], n[1] + n[2]};
                default: return n.clone();
            }
        }
        switch (shape.kind) {
            case RECT:
            case ELLIPSE: return new float[] {fit.x(n[0]), fit.y(n[1]), fit.x(n[0] + n[2]), fit.y(n[1] + n[3])};
            case CIRCLE: {
                float radius = n[2] * fit.shortSide();
                return new float[] {fit.x(n[0]) - radius, fit.y(n[1]) - radius, fit.x(n[0]) + radius, fit.y(n[1]) + radius};
            }
            case LINE: return new float[] {fit.x(n[0]), fit.y(n[1]), fit.x(n[2]), fit.y(n[3])};
            default: return new float[] {fit.x(n[0]), fit.y(n[1])};
        }
    }
}
