package dev.earclean.preview;

/** Geometry shared by drawing, cover hit testing and local regression checks. */
final class UiGeometry {
    private UiGeometry() {}

    static int reorderTarget(int from, float requestedTop, float rowHeight,
                             float[] centers) {
        // Use the pointer's intended position, not the visual card's clamped position.
        float center = requestedTop + rowHeight / 2f;
        int to = from;
        for (int i = 0; i < centers.length; i++) {
            if (i < from && center <= centers[i]) return i;
            if (i > from && center >= centers[i]) to = i;
        }
        return to;
    }

    static final class Lens {
        final float x, y, radius;

        Lens(float x, float y, float radius) {
            this.x = x;
            this.y = y;
            this.radius = radius;
        }
    }

    static Lens lens(float width, float height) {
        return new Lens(width / 2f, height / 2f, Math.min(width, height) * .4425f);
    }
}
