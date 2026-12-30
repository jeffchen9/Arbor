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

import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.preset.DecoratorSettings;
import com.jeffch.arbor.preset.WeightedBlocks;

import java.util.*;

/**
 * Moss in the place of logs, and fungus and lichen on their faces. They come after the tree's roots and any shade its
 * forest casts, as they grow thicker where less light reaches. Each rolls from its own stream.
 */
public final class Growths {
    private static final int ROLL_BLOCK = 2;
    private static final int ROLL_SCATTER = 5;
    private static final int ROLL_SIZE = 6;
    private static final int ROLL_TREE = 7;
    /**
     * How far chance alone moves a fungus or lichen up or down the order, against a patch's 0 to 1.
     */
    private static final double SCATTER = 0.35;
    private static final Set<String> VEINS = DecoratorSettings.Growth.VEINS;
    /**
     * Marks a spot on top of a block rather than on one of its sides.
     */
    private static final int ON_TOP = -1;

    private Growths() {
    }

    /**
     * @param grid   The tree's shapes; growths are added to it.
     * @param roots  Cells of root wood, which nothing grows on: real ground may move the roots.
     * @param buried Which cells are under the ground.
     * @param light  Light reaching a cell.
     * @return The cells of fungus and lichen added, as {@link ShapeGrid#key}.
     */
    public static Set<Long> apply(ShapeGrid grid, DecoratorSettings settings, long seed, Set<Long> roots,
                                  ShapeGrid.VoxelTest buried, Light light) {
        if (!settings.anyGrowth() || grid.isEmpty()) {
            return Set.of();
        }
        int lowest = grid.min()[1];
        int highest = grid.max()[1];
        Map<Long, Double> known = new HashMap<>();
        Light once = (x, y, z) -> known.computeIfAbsent(ShapeGrid.key(x, y, z), key -> light.at(x, y, z));
        if (settings.moss().enabled()) {
            moss(grid, settings.moss(), seed, lowest, highest, roots, buried, once);
        }
        Set<Long> added = new HashSet<>();
        if (settings.fungus().enabled()) {
            cling(grid, settings.fungus(), "fungus", seed, lowest, highest, roots, buried, once, added);
        }
        if (settings.lichen().enabled()) {
            cling(grid, settings.lichen(), "lichen", seed, lowest, highest, roots, buried, once, added);
        }
        return added;
    }

    /**
     * Turns the highest-scoring exposed logs to moss, so they form patches, more of them where it is shady.
     */
    private static void moss(ShapeGrid grid, DecoratorSettings.Moss moss, long seed, int lowest, int highest,
                             Set<Long> roots, ShapeGrid.VoxelTest buried, Light light) {
        long place = Decorators.stream(seed, "moss/place");
        ValueNoise3 clump = new ValueNoise3(Decorators.stream(seed, "moss/clump"));
        double patch = moss.patchSize();
        List<Spot> spots = new ArrayList<>();
        double[] wanted = {0};
        grid.forEachSorted((x, y, z, shape) -> {
            if (!(shape instanceof Shape.FullBlock log) || log.cutEnd() || roots.contains(ShapeGrid.key(x, y, z))
                    || !Decorators.inHeight(y, lowest, highest, moss.minHeight(), moss.maxHeight())) {
                return;
            }
            double brightest = -1;
            for (int[] face : Decorators.FACES) {
                int fx = x + face[0];
                int fy = y + face[1];
                int fz = z + face[2];
                if (grid.get(fx, fy, fz) == null && !buried.matches(fx, fy, fz)) {
                    brightest = Math.max(brightest, light.at(fx, fy, fz));
                }
            }
            if (brightest < 0) {
                return;
            }
            double lift = grid.get(x, y + 1, z) == null ? moss.upward() : 0;
            wanted[0] += share(moss.amount(), moss.shade(), brightest);
            spots.add(new Spot(x, y, z, ON_TOP, clump.at(x / patch, y / patch, z / patch) + lift
                    + moss.shade() * (1 - brightest)));
        });
        for (Spot spot : best(spots, wanted[0])) {
            String block = moss.blocks().pickBlock(PlantLayerPlacer.roll(place, spot.x(), spot.y(), spot.z(), ROLL_BLOCK));
            if (block != null) {
                grid.put(spot.x(), spot.y(), spot.z(), new Shape.Plant(block, PlantHalf.FULL));
            }
        }
    }

    /**
     * Puts fungus or lichen in open cells against full faces of the wood: the sides of logs and the backs of stairs, and
     * for coral fans and veins the tops of logs too.
     */
    private static void cling(ShapeGrid grid, DecoratorSettings.Growth growth, String name, long seed, int lowest,
                              int highest, Set<Long> roots, ShapeGrid.VoxelTest buried, Light light, Set<Long> added) {
        long place = Decorators.stream(seed, name + "/place");
        if (PlantLayerPlacer.roll(place, 0, 0, 0, ROLL_TREE) >= growth.trees()) {
            return;
        }
        ValueNoise3 clump = new ValueNoise3(Decorators.stream(seed, name + "/clump"));
        double patch = growth.patchSize();
        WeightedBlocks blocks = growth.blocks();
        Map<Long, Spot> spots = new LinkedHashMap<>();
        double[] wanted = {0};
        grid.forEachSorted((x, y, z, shape) -> {
            if (roots.contains(ShapeGrid.key(x, y, z))
                    || !Decorators.inHeight(y, lowest, highest, growth.minHeight(), growth.maxHeight())) {
                return;
            }
            for (int side = ON_TOP; side < Direction.values().length; side++) {
                Direction out = side == ON_TOP ? null : Direction.values()[side];
                int sx = out == null ? x : x + out.dx();
                int sy = out == null ? y + 1 : y;
                int sz = out == null ? z : z + out.dz();
                long key = ShapeGrid.key(sx, sy, sz);
                if (!(out == null ? isFull(shape) : isFull(shape) || isBackOfStair(shape, out))
                        || grid.get(sx, sy, sz) != null || buried.matches(sx, sy, sz) || spots.containsKey(key)) {
                    continue;
                }
                String block = blocks.pickBlock(PlantLayerPlacer.roll(place, sx, sy, sz, ROLL_BLOCK));
                if (block == null || (out == null ? !growsOnTop(block) : !DecoratorSettings.Growth.clings(block))) {
                    continue;
                }
                double reaching = light.at(sx, sy, sz);
                wanted[0] += share(growth.amount(), growth.shade(), reaching);
                spots.put(key, new Spot(sx, sy, sz, side, clump.at(sx / patch, sy / patch, sz / patch)
                        + growth.shade() * (1 - reaching)
                        + SCATTER * PlantLayerPlacer.roll(place, sx, sy, sz, ROLL_SCATTER)));
            }
        });
        for (Spot spot : best(new ArrayList<>(spots.values()), wanted[0])) {
            String block = blocks.pickBlock(PlantLayerPlacer.roll(place, spot.x(), spot.y(), spot.z(), ROLL_BLOCK));
            Decorators.put(grid, spot.x(), spot.y(), spot.z(), new Shape.Plant(turned(block, spot.side(),
                    PlantLayerPlacer.roll(place, spot.x(), spot.y(), spot.z(), ROLL_SIZE)), PlantHalf.SINGLE));
            added.add(ShapeGrid.key(spot.x(), spot.y(), spot.z()));
        }
    }

    /**
     * The chance a spot is covered. In half light it is the amount itself; shade raises it and sun lowers it.
     *
     * @param shade How much the light matters, from 0 to 1.
     */
    private static double share(double amount, double shade, double light) {
        return 1 - Math.pow(1 - amount, 1 - shade + shade * 2 * (1 - light));
    }

    private static List<Spot> best(List<Spot> spots, double wanted) {
        spots.sort(Comparator.comparingDouble(Spot::score).reversed());
        return spots.subList(0, Math.min(spots.size(), (int) Math.round(wanted)));
    }

    private static boolean isFull(Shape shape) {
        return shape instanceof Shape.FullBlock || shape instanceof Shape.Plant(String block, PlantHalf half)
                && half == PlantHalf.FULL && Decorators.isCube(block);
    }

    private static boolean isBackOfStair(Shape shape, Direction out) {
        return shape instanceof Shape.Stair stair && stair.facing() == out
                && stair.form() != StairForm.OUTER_LEFT && stair.form() != StairForm.OUTER_RIGHT;
    }

    private static boolean growsOnTop(String block) {
        String name = bare(block);
        return name.endsWith("_mushroom") && !name.equals("shelf_mushroom") || name.endsWith("_wall_fan") || VEINS.contains(name) && !name.equals("vine");
    }

    /**
     * The block turned to hold on to what is behind it, or below it on top of a block. A shelf mushroom without an age
     * comes out small or big.
     */
    static String turned(String block, int side, double size) {
        String name = bare(block);
        if (block.equals(TreeBlocks.stateless(block)) && name.equals("shelf_mushroom")) {
            block += size < 0.5 ? "[age=0]" : "[age=1]";
        }
        if (VEINS.contains(name)) {
            return Decorators.withState(block, side == ON_TOP ? "[down=true]"
                    : "[" + lower(Direction.values()[side].opposite()) + "=true]");
        }
        return side == ON_TOP ? block.replace("_wall_fan", "_fan")
                : Decorators.withState(block, "[facing=" + lower(Direction.values()[side]) + "]");
    }

    private static String lower(Direction direction) {
        return direction.name().toLowerCase(Locale.ROOT);
    }

    private static String bare(String block) {
        return TreeBlocks.stateless(block).replace("minecraft:", "");
    }

    /**
     * Light reaching a cell of the tree's grid, from 0 to 1.
     */
    @FunctionalInterface
    public interface Light {
        double at(int x, int y, int z);
    }

    private record Spot(int x, int y, int z, int side, double score) {
    }
}
