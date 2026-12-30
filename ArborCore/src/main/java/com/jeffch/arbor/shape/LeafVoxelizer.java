/*
 *     Arbor: Procedural Voxel Tree Generation.
 *     Copyright (C) 2026  Jeff Chen
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.jeffch.arbor.shape;

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.GenerationLimitException;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts dense leaf density into leaf blocks. Plants are placed afterwards by {@link PlantLayerPlacer}.
 */
public final class LeafVoxelizer {
    private static final double EDGE_SPREAD = 0.25;

    /** Leaf density at which Conquest Reforged's leaves start. */
    private static final double BUSHY_DENSITY = 0.4;
    /** Share of those blocks that get one. Each reaches half a block past its own, so the crown still closes. */
    private static final double BUSHY_SHARE = 0.5;
    /** Leaf density at which boughs of needles start. They are flat, so every block of the rim gets one. */
    private static final double BOUGH_DENSITY = 0.25;
    /** Leaf density at which hanging twigs start, and the share of the crown's lower rim that gets them. */
    private static final double TWIG_DENSITY = 0.3;
    private static final double TWIG_SHARE = 0.3;

    private LeafVoxelizer() {
    }

    /**
     * Fills the empty voxels of the crown with Conquest Reforged's leaves, which need fewer blocks than vanilla's.
     *
     * @param density Leaf density.
     * @param grid    The tree's shapes; leaves are added to it.
     * @param budget  Work limit.
     * @param leaves  Leaves of the whole tree.
     * @param amount  Multiplier for how many blocks get leaves; 0 leaves the tree bare.
     */
    public static void conquest(DensityField density, long seed, ShapeGrid grid, GenerationBudget budget, ConquestLeaves leaves,
                                double amount) {
        if (density.isEmpty() || amount <= 0) {
            return;
        }
        int[] min = density.min();
        int[] size = density.dimensions();
        budget.charge(density.data().length);
        TreeRandom random = TreeRandom.forPath(seed, "leaf-shapes");
        for (int z = min[2]; z < min[2] + size[2]; z++) {
            for (int y = min[1]; y < min[1] + size[1]; y++) {
                for (int x = min[0]; x < min[0] + size[0]; x++) {
                    double here = density.get(x, y, z);
                    if (grid.get(x, y, z) != null) {
                        continue;
                    }
                    boolean extra = switch (leaves.rim()) {
                        case BOUGH -> here >= BOUGH_DENSITY && covers(random, amount);
                        case TWIGS -> here >= TWIG_DENSITY && density.get(x, y - 1, z) < TWIG_DENSITY && random.nextDouble() < TWIG_SHARE * amount;
                        case LEAVES, TUFTS -> false;
                    };
                    if (here >= BUSHY_DENSITY && random.nextDouble() < BUSHY_SHARE * amount) {
                        grid.put(x, y, z, foliage(density, x, y, z, leaves, random));
                    } else if (extra) {
                        int heading = rim(density, x, y, z);
                        if (heading >= 0) {
                            grid.put(x, y, z, rim(leaves, heading, random));
                        }
                    }
                }
            }
        }
        // No twig in the crown stands bare above its leaves, at the top above all.
        List<int[]> wood = new ArrayList<>();
        grid.forEachSorted((x, y, z, shape) -> {
            if (shape instanceof Shape.Piece) {
                wood.add(new int[]{x, y, z});
            }
        });
        int[] highest = null;
        for (int[] at : wood) {
            highest = highest == null || at[1] > highest[1] ? at : highest;
            int[] best = {at[0], at[1] + 1, at[2]};
            double densest = grid.get(best[0], best[1], best[2]) == null ? 0 : -1;
            boolean crown = false;
            boolean covered = false;
            for (int i = 0; i < 27; i++) {
                int[] cell = {at[0] + i % 3 - 1, at[1] + i / 9 - 1, at[2] + i / 3 % 3 - 1};
                Shape there = grid.get(cell[0], cell[1], cell[2]);
                double here = density.get(cell[0], cell[1], cell[2]);
                crown |= here > 0;
                covered |= there instanceof Shape.Foliage && cell[1] >= at[1];
                if (there == null && cell[1] >= at[1] && here > densest) {
                    densest = here;
                    best = cell;
                }
            }
            if (crown && !covered && densest >= 0 && covers(random, amount)) {
                grid.put(best[0], best[1], best[2], foliage(density, best[0], best[1], best[2], leaves, random));
            }
            // Nor does a conifer's branch poke out bare past its needles.
            int out = crown && leaves.rim() == ConquestLeaves.Rim.BOUGH ? rim(density, at[0], at[1], at[2]) : -1;
            if (out >= 0) {
                int x = at[0] + new int[]{0, 1, 0, -1}[out / 3];
                int z = at[2] + new int[]{-1, 0, 1, 0}[out / 3];
                if (grid.get(x, at[1], z) == null && covers(random, amount)) {
                    grid.put(x, at[1], z, rim(leaves, out, random));
                }
            }
        }
        if (highest != null && !leaves.top().isEmpty()) {
            grid.put(highest[0], highest[1] + 1, highest[2], new Shape.Foliage(leaves, ConquestLeaves.Part.TOP, 0));
        }
        if (grid.size() > ShapeGrid.MAX_SHAPES) {
            throw new GenerationLimitException("tree exceeds the limit of " + ShapeGrid.MAX_SHAPES + " shapes");
        }
    }

    /** Whether a spot that normally always gets leaves still does with a lower amount. */
    private static boolean covers(TreeRandom random, double amount) {
        return amount >= 1 || random.nextDouble() < amount;
    }

    private static Shape foliage(DensityField density, int x, int y, int z, ConquestLeaves leaves,
                                 TreeRandom random) {
        boolean shaped = leaves.rim() == ConquestLeaves.Rim.BOUGH || leaves.rim() == ConquestLeaves.Rim.TUFTS;
        int heading = shaped ? rim(density, x, y, z) : -1;
        return heading < 0 ? new Shape.Foliage(leaves, ConquestLeaves.Part.INSIDE, 0)
                : rim(leaves, leaves.rim() == ConquestLeaves.Rim.BOUGH ? heading : 0, random);
    }

    /**
     * A block of the crown's rim. Boughs come in mixed heights and kinds, or they would lie in shelves a block apart.
     */
    private static Shape rim(ConquestLeaves leaves, int heading, TreeRandom random) {
        int bough = leaves.rim() == ConquestLeaves.Rim.BOUGH ? (int) (random.nextDouble() * ConquestLeaves.BOUGHS) : 0;
        return new Shape.Foliage(leaves, ConquestLeaves.Part.RIM, heading + ConquestLeaves.HEADINGS * bough);
    }

    /**
     * Which way is out of the crown for a block at its rim, or -1 for one further inside.
     */
    private static int rim(DensityField density, int x, int y, int z) {
        double outX = 0;
        double outZ = 0;
        for (int i = 0; i < 75; i++) {
            int dx = i % 5 - 2;
            int dz = i / 5 % 5 - 2;
            double there = density.get(x + dx, y + i / 25 - 1, z + dz);
            outX -= dx * there;
            outZ -= dz * there;
        }
        double length = Math.hypot(outX, outZ);
        if (length == 0 || density.get(x + (int) Math.round(outX / length), y, z + (int) Math.round(outZ / length)) >= BUSHY_DENSITY) {
            return -1;
        }
        return ConquestLeaves.heading(outX, outZ);
    }

    /**
     * Fills only empty voxels, so wood always stays. A leaf block density of 0 turns this off, and so does a leaf
     * block that is off for the tree.
     *
     * @param density      Leaf density.
     * @param settings     Voxelizer settings.
     * @param grid         The tree's shapes; leaves are added to it.
     * @param budget       Work limit.
     * @param availability Which shapes the tree blocks allow.
     */
    public static void apply(DensityField density, VoxelSettings settings, long seed, ShapeGrid grid,
                             GenerationBudget budget, ShapeAvailability availability) {
        if (settings.leafBlockDensity() <= 0 || density.isEmpty() || !availability.leaves()) {
            return;
        }
        int[] min = density.min();
        int[] size = density.dimensions();
        float[] data = density.data();
        budget.charge(data.length);
        TreeRandom random = TreeRandom.forPath(seed, "leaf-shapes");
        double lowest = settings.leafBlockDensity() * (1 - settings.voxelRandomness() * EDGE_SPREAD);
        int index = 0;
        for (int dz = 0; dz < size[2]; dz++) {
            for (int dy = 0; dy < size[1]; dy++) {
                for (int dx = 0; dx < size[0]; dx++, index++) {
                    double value = data[index];
                    if (value < lowest) {
                        continue;
                    }
                    double edgeRoll = random.nextDouble();
                    int x = min[0] + dx;
                    int y = min[1] + dy;
                    int z = min[2] + dz;
                    if (grid.get(x, y, z) != null) {
                        continue;
                    }
                    double blockDensity = settings.leafBlockDensity()
                            * (1 + settings.voxelRandomness() * EDGE_SPREAD * (2 * edgeRoll - 1));
                    if (value >= blockDensity) {
                        grid.put(x, y, z, new Shape.Leaves());
                    }
                    if (grid.size() > ShapeGrid.MAX_SHAPES) {
                        throw new GenerationLimitException("tree exceeds the limit of " + ShapeGrid.MAX_SHAPES + " shapes");
                    }
                }
            }
        }
    }
}
