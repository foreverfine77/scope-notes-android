package dev.earclean.preview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Repeats filled motifs in the viewfinder, outside the aperture and controls. */
final class LensPattern {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] motifs;
    private final Path centerMotif;
    private final float step, size, smallScale;

    LensPattern(Context context, int color) {
        paint.setColor(color);
        step = context.getResources().getDimension(R.dimen.lens_pattern_spacing);
        size = context.getResources().getDimension(R.dimen.lens_pattern_radius);
        smallScale = context.getResources().getDimension(R.dimen.lens_pattern_small_radius) / size;
        String[] names = context.getResources().getStringArray(R.array.lens_pattern_motifs);
        centerMotif = motif("spark");
        motifs = new Path[names.length];
        for (int i = 0; i < names.length; i++) motifs[i] = motif(names[i]);
    }

    void draw(Canvas canvas, int width, int height, UiGeometry.Lens lens,
              float excludedRadius, View control) {
        float clear = excludedRadius + size;
        int row = 0;
        for (float y = step / 2f; y < height - size; y += step, row++) {
            // Mirror the sloped rows from the center so both sides have the same rhythm.
            float offset = (row % 2) * step / 2f;
            int pair = 0;
            for (float distance = offset; lens.x + distance + size < width; distance += step, pair++) {
                float scale = (row / 2 + pair) % 2 == 0 ? 1f : smallScale;
                Path shape = distance == 0 ? centerMotif : motifs[(row + pair) % motifs.length];
                drawMotif(canvas, shape, lens.x + distance, y, scale, false, lens, clear, control);
                if (distance != 0) {
                    drawMotif(canvas, shape, lens.x - distance, y, scale, true, lens, clear, control);
                }
            }
        }
    }

    private void drawMotif(Canvas canvas, Path shape, float x, float y, float scale, boolean mirrored,
                           UiGeometry.Lens lens, float clear, View control) {
        float dx = x - lens.x, dy = y - lens.y;
        if (dx * dx + dy * dy <= clear * clear) return;
        if (control != null && (overlaps(control, x, y) || overlaps(control, 2 * lens.x - x, y))) return;
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(mirrored ? -scale : scale, scale);
        canvas.drawPath(shape, paint);
        canvas.restore();
    }

    private boolean overlaps(View control, float x, float y) {
        return x + size >= control.getLeft() && x - size <= control.getRight()
                && y + size >= control.getTop() && y - size <= control.getBottom();
    }

    private Path motif(String name) {
        Path path = new Path();
        switch (name) {
            case "star":
                for (int i = 0; i < 10; i++) {
                    double angle = i * Math.PI / 5 - Math.PI / 2;
                    float radius = i % 2 == 0 ? size : size * .45f;
                    float x = radius * (float) Math.cos(angle), y = radius * (float) Math.sin(angle);
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                path.close();
                break;
            case "moon":
                path.addCircle(0, 0, size, Path.Direction.CW);
                Path cutout = new Path();
                cutout.addCircle(size * .52f, -size * .28f, size * .84f, Path.Direction.CW);
                path.op(cutout, Path.Op.DIFFERENCE);
                break;
            case "spark":
                path.moveTo(0, -size);
                path.quadTo(size * .25f, -size * .25f, size, 0);
                path.quadTo(size * .25f, size * .25f, 0, size);
                path.quadTo(-size * .25f, size * .25f, -size, 0);
                path.quadTo(-size * .25f, -size * .25f, 0, -size);
                path.close();
                break;
            default:
                throw new IllegalArgumentException("Unknown lens motif: " + name);
        }
        return path;
    }
}
