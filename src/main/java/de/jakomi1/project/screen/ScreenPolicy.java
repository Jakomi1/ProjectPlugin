package de.jakomi1.project.screen;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BlockVector;

/**
 * Policy which defines limits and geometry math of screens.
 */
public final class ScreenPolicy {

    /**
     * Number of map tiles the renderer is allowed to push per second. One map is
     * one 128x128 update, so a 10x6 wall running at 20 fps needs 1200.
     */
    public static final double DEFAULT_RENDER_BUDGET = 1600.0D;

    private ScreenPolicy() {
    }

    public static int maxDimension(int configured) {
        return Math.max(1, Math.min(50, configured));
    }

    public static int maxTotalMaps(int configured) {
        return Math.max(1, Math.min(2500, configured));
    }

    public static BlockVector secondCorner(BlockVector first, BlockFace face, int width, int height) {
        BlockVector second = first.clone();
        second.setY(first.getBlockY() - height + 1);

        switch (face) {
            case NORTH -> second.setX(first.getBlockX() - width + 1);
            case SOUTH -> second.setX(first.getBlockX() + width - 1);
            case EAST -> second.setZ(first.getBlockZ() - width + 1);
            case WEST -> second.setZ(first.getBlockZ() + width - 1);
            default -> throw new IllegalArgumentException("Screen must be vertical");
        }
        return second;
    }

    public static boolean isSizeAllowed(BlockVector first, BlockVector second, BlockFace face,
                                       int maxWidth, int maxHeight, int maxMaps) {
        int width = width(first, second, face);
        int height = height(first, second);
        return width >= 1
                && height >= 1
                && width <= maxWidth
                && height <= maxHeight
                && (long) width * height <= maxMaps;
    }

    public static int width(BlockVector first, BlockVector second, BlockFace face) {
        return switch (face) {
            case NORTH, SOUTH -> Math.abs(first.getBlockX() - second.getBlockX()) + 1;
            case EAST, WEST -> Math.abs(first.getBlockZ() - second.getBlockZ()) + 1;
            default -> 0;
        };
    }

    public static int height(BlockVector first, BlockVector second) {
        return Math.abs(first.getBlockY() - second.getBlockY()) + 1;
    }

    public static double effectiveFps(double configuredFps, boolean adaptive, int width, int height,
                                     double configuredBudget, double configuredMinimum) {
        double requested = Math.max(0.1, Math.min(20, configuredFps));
        if (!adaptive || width <= 0 || height <= 0) {
            return requested;
        }

        long maps = Math.max(1L, (long) width * height);
        double budget = Math.max(1, configuredBudget);
        double minimum = Math.max(0.1, Math.min(requested, configuredMinimum));
        return Math.min(requested, Math.max(minimum, budget / maps));
    }
}
