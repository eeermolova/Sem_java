package org.example;

import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;

final class OverlayPlacement {
    private static final double GAP = 10;

    private OverlayPlacement() {}

    static Rectangle2D report(Rectangle2D cat, Rectangle2D screen, double width, double height) {
        double right = cat.getMaxX() + GAP;
        double left = cat.getMinX() - width - GAP;
        double above = cat.getMinY() - height - GAP;
        double below = cat.getMaxY() + GAP;
        return pick(screen, width, height, List.of(cat), new Point2D(right, above),
            new Point2D(right, cat.getMinY() - 24), new Point2D(left, cat.getMinY() - 24),
            new Point2D(right, below));
    }

    static Rectangle2D speech(Rectangle2D cat, Rectangle2D screen, Rectangle2D report,
                              double width, double height) {
        double x = cat.getMinX() + 16;
        double above = cat.getMinY() - height - GAP;
        double right = cat.getMaxX() + GAP;
        double left = cat.getMinX() - width - GAP;
        double below = cat.getMaxY() + GAP;
        List<Rectangle2D> avoid = report == null ? List.of(cat) : List.of(cat, report);
        return pick(screen, width, height, avoid, new Point2D(x, above),
            new Point2D(cat.getMinX() + cat.getWidth() / 2 - width + 32, above), new Point2D(right, cat.getMinY()),
            new Point2D(left, cat.getMinY()), new Point2D(x, below));
    }

    private static Rectangle2D pick(Rectangle2D screen, double width, double height,
                                    List<Rectangle2D> avoid, Point2D... preferred) {
        List<Point2D> candidates = new ArrayList<>(List.of(preferred));
        // The extra candidates help when an open report occupies one of the preferred positions.
        for (Rectangle2D box : avoid) {
            double left = box.getMinX() - width - GAP, right = box.getMaxX() + GAP;
            double top = box.getMinY() - height - GAP, bottom = box.getMaxY() + GAP;
            candidates.addAll(List.of(new Point2D(left, top), new Point2D(right, top),
                new Point2D(left, bottom), new Point2D(right, bottom),
                new Point2D(left, box.getMinY()), new Point2D(right, box.getMinY()),
                new Point2D(box.getMinX(), top), new Point2D(box.getMinX(), bottom)));
        }
        Rectangle2D best = null;
        double bestOverlap = Double.POSITIVE_INFINITY;
        for (Point2D point : candidates) {
            double x = clamp(point.getX(), screen.getMinX(), screen.getMaxX() - width);
            double y = clamp(point.getY(), screen.getMinY(), screen.getMaxY() - height);
            var candidate = new Rectangle2D(x, y, width, height);
            double overlap = avoid.stream().mapToDouble(box -> intersection(candidate, box)).sum();
            if (overlap == 0) return candidate;
            if (overlap < bestOverlap) {
                bestOverlap = overlap;
                best = candidate;
            }
        }
        return best;
    }

    private static double intersection(Rectangle2D a, Rectangle2D b) {
        return Math.max(0, Math.min(a.getMaxX(), b.getMaxX()) - Math.max(a.getMinX(), b.getMinX()))
            * Math.max(0, Math.min(a.getMaxY(), b.getMaxY()) - Math.max(a.getMinY(), b.getMinY()));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }
}
