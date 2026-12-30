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

import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.FlareSettings;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.ParamResolver;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Skeleton;

import java.util.*;
import java.util.stream.IntStream;

/**
 * Surface roots run out from some of a trunk's flare lobes, along the ground. They are not branches, so nothing else
 * about the tree depends on them. The grid holds only what stands above the ground; the depth below it is added where
 * there is ground to go into, by exports and by the forest.
 */
public final class RootPlacer {

    /**
     * One column of a root: {@code height} blocks from the layer {@code ground} up.
     */
    public record Column(int x, int ground, int z, int height) {
    }

    /**
     * A part block {@code above} the layer {@code ground}, which smooths a root.
     */
    public record Trim(int x, int ground, int z, int above) {
        public int y() {
            return ground + above;
        }
    }

    /**
     * @param cells Grid cells, as {@link ShapeGrid#key}, that hold root wood or its smoothing, and none of the trunk's own.
     * @param paths Each root's columns, from the trunk outward.
     * @param trims Stairs and slabs that smooth the roots.
     * @param depth Blocks each column continues below the ground.
     */
    public record Roots(Set<Long> cells, List<List<Column>> paths, List<Trim> trims, int depth) {
        public static final Roots NONE = new Roots(Set.of(), List.of(), List.of(), 0);
    }

    /**
     * A point on a root's middle line, with the root's true radius there, which decides its smoothing.
     */
    private record SpinePoint(double x, double z, double radius) {
    }

    /**
     * The two bends of different size that one root winds in.
     *
     * @param twist Largest turn of the wider bend, in radians either side of the heading.
     * @param side  -1 or 1: which way the wider bend turns first.
     * @param wide  Length of the wider bend in blocks.
     * @param tight Length of the tighter bend in blocks.
     * @param phase Where in the tighter bend the root starts, in radians.
     */
    private record Winding(double twist, double side, double wide, double tight, double phase) {
        static Winding random(double twist, TreeRandom random) {
            double side = random.nextDouble() < 0.5 ? -1 : 1;
            double wide = random.range(3, 5);
            double tight = random.range(2, 3);
            return new Winding(twist, side, wide, tight, random.range(0, 2 * Math.PI));
        }

        /** The turn away from the root's heading, this far beyond the trunk. It eases in over the first block. */
        double turn(double beyond) {
            return twist * Math.min(1, beyond)
                    * (side * StrictMath.sin(2 * Math.PI * beyond / wide)
                    + 0.5 * StrictMath.sin(2 * Math.PI * beyond / tight + phase));
        }
    }

    /**
     * The block a root is made of: wood with bark on every side.
     */
    public static final Shape.FullBlock SHAPE = LogRasterizer.JUNCTION;

    /** How hard a root twists for each unit of flare noise, in radians. */
    private static final double TWIST_PER_NOISE = 3.5;
    /** Distance between the points a root is traced through, in blocks. */
    private static final double STEP = 0.5;
    /** A root's true radius where it leaves the trunk, and how much of it is gone at the tip. */
    private static final double SPINE_RADIUS = 1.15;
    private static final double SPINE_TAPER = 0.4;
    /** A column itself and its four sides. */
    private static final int[][] AROUND = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private RootPlacer() {
    }

    /**
     * Adds the roots of every trunk to the cells of the grid that hold no full block.
     */
    public static Roots apply(Skeleton skeleton, SpeciesPreset preset, long seed, ShapeGrid grid, GroundPlane ground,
                              GenerationBudget budget, ShapeAvailability availability) {
        FlareSettings settings = preset.levels().get(0).flares();
        if (settings.rootLength() <= 0 || settings.lobes() <= 0 || !preset.levels().get(0).wood()) {
            return Roots.NONE;
        }
        double scale = preset.tree().sizeScale();
        double reach = settings.rootLength() * scale;
        int tall = (int) Math.max(1, Math.round(settings.rootHeight() * scale));
        int depth = (int) Math.round(settings.rootDepth() * scale);
        // Longer roots come in greater number, so both follow the tree's size.
        int wanted = (int) Math.clamp(Math.round(reach), 2, 4);
        ParamResolver resolver = new ParamResolver(seed);

        List<Branch> trunks = skeleton.branches().stream().filter(branch -> branch.level() == 0).toList();
        List<double[]> bases = trunks.stream().map(trunk -> LogRasterizer.atGround(trunk.nodes())).toList();
        // The middle of a clump of stems.
        double midX = bases.stream().mapToDouble(at -> at[0]).average().orElse(0);
        double midZ = bases.stream().mapToDouble(at -> at[1]).average().orElse(0);

        Set<Long> cells = new HashSet<>();
        Set<Long> trunkCells = new HashSet<>();
        List<List<Column>> paths = new ArrayList<>();
        List<SpinePoint> spine = new ArrayList<>();
        for (int stem = 0; stem < trunks.size(); stem++) {
            Branch trunk = trunks.get(stem);
            double[] base = bases.get(stem);
            double firstLobe = new FlareField(trunk, settings, scale, resolver, seed).angle();
            double lobeSpacing = 2 * Math.PI / settings.lobes();
            List<Integer> open = new ArrayList<>(IntStream.range(0, settings.lobes()).boxed().toList());
            if (trunks.size() > 1) {
                // Stems of a clump grow one root each, away from the others, so the base does not crowd.
                double outward = StrictMath.atan2(base[1] - midZ, base[0] - midX);
                int away = Collections.max(open, Comparator.comparingDouble(
                        lobe -> StrictMath.cos(firstLobe + lobe * lobeSpacing - outward)));
                open = new ArrayList<>(List.of(away));
            }
            double radius = trunk.nodes().get(0).radius();
            TreeRandom random = TreeRandom.forPath(seed, trunk.pathId() + "#roots");
            // Some lobes stay bare, for uneven spacing.
            for (int root = Math.min(open.size(), wanted); root > 0; root--) {
                int lobe = open.remove((int) (random.nextDouble() * open.size()));
                // Roots leave unevenly: each its own heading, length and winding.
                double heading = firstLobe + lobe * lobeSpacing + settings.noise() * random.range(-1, 1);
                double length = radius + reach * (1 + settings.noise() * random.range(-1, 1));
                Winding winding = Winding.random(settings.noise() * TWIST_PER_NOISE, random);
                List<Column> path = trace(base, radius, heading, length, winding, tall, ground, spine);
                fill(path, grid, cells, trunkCells);
                paths.add(path);
            }
        }
        List<Trim> trims = preset.shapes().smoothRoots()
                ? smooth(paths, spine, cells, grid, ground, preset.shapes(), budget, availability) : List.of();
        // The trunk still stands on these where its roots find no ground.
        cells.removeAll(trunkCells);
        return new Roots(cells, paths, trims, depth);
    }

    /**
     * The columns one root passes through, from the trunk's middle outward, each touching the last by a side.
     *
     * @param base   Where the trunk meets the ground, as x and z.
     * @param radius Trunk radius there.
     * @param length Length of the root from the trunk's middle.
     * @param tall   Height of the root against the trunk.
     * @param spine  Receives the root's middle line.
     */
    private static List<Column> trace(double[] base, double radius, double heading, double length, Winding winding,
                                      int tall, GroundPlane ground, List<SpinePoint> spine) {
        List<Column> path = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Vector3d point = new Vector3d(base[0], 0, base[1]);
        double travelled = 0;
        for (double along = 0; along < length + STEP; along += STEP) {
            double distance = Math.min(along, length);
            double direction = heading + winding.turn(Math.max(0, distance - radius));
            double step = distance - travelled;
            Vector3d next = point.add(
                    new Vector3d(StrictMath.cos(direction) * step, 0, StrictMath.sin(direction) * step));
            // Only the block against the trunk rises above one.
            int height = along <= radius + 1 ? tall : 1;
            for (int[] voxel : VoxelPaths.sixConnected(point, next)) {
                int x = voxel[0];
                int z = voxel[2];
                if (visited.add(ShapeGrid.key(x, 0, z))) {
                    path.add(new Column(x, surface(ground, x, z), z, height));
                }
            }
            double taper = Math.clamp((along - radius) / Math.max(1, length - radius), 0, 1);
            spine.add(new SpinePoint(next.x(), next.z(), SPINE_RADIUS - SPINE_TAPER * taper));
            point = next;
            travelled = distance;
        }
        return path;
    }

    /**
     * Puts a root's wood into the grid. It takes over plants and part blocks, such as a smoothed trunk's stairs, to
     * stay one piece.
     *
     * @param trunkCells Receives the cells where it took over wood.
     */
    private static void fill(List<Column> path, ShapeGrid grid, Set<Long> cells, Set<Long> trunkCells) {
        for (Column column : path) {
            for (int y = column.ground(); y < column.ground() + column.height(); y++) {
                Shape old = grid.get(column.x(), y, column.z());
                long key = ShapeGrid.key(column.x(), y, column.z());
                if (!(old instanceof Shape.FullBlock)) {
                    grid.put(column.x(), y, column.z(), SHAPE);
                    if (old != null && !(old instanceof Shape.Plant) && !cells.contains(key)) {
                        trunkCells.add(key);
                    }
                    cells.add(key);
                }
            }
        }
    }

    /**
     * Treats the empty voxels beside and on the roots as trunk smoothing treats those around a trunk. The new cells
     * join {@code cells}.
     */
    private static List<Trim> smooth(List<List<Column>> paths, List<SpinePoint> spine, Set<Long> cells, ShapeGrid grid,
                                     GroundPlane ground, VoxelSettings settings, GenerationBudget budget,
                                     ShapeAvailability availability) {
        Map<Long, Double> clearance = new HashMap<>();
        Map<Long, Trim> candidates = new LinkedHashMap<>();
        Set<Long> grounded = new HashSet<>();
        for (List<Column> path : paths) {
            for (Column column : path) {
                for (int[] side : AROUND) {
                    int x = column.x() + side[0];
                    int z = column.z() + side[1];
                    int floor = surface(ground, x, z);
                    for (int above = 0; above <= column.height(); above++) {
                        int y = column.ground() + above;
                        // Only empty voxels that the ground or a root holds up, so no walls or fences appear and
                        // nothing is buried.
                        boolean held = y == floor
                                || y > floor && grid.get(x, y - 1, z) instanceof Shape.FullBlock;
                        if (!held || grid.get(x, y, z) != null) {
                            continue;
                        }
                        long key = ShapeGrid.key(x, y, z);
                        clearance.put(key, Math.min(depthInside(spine, x, z), settings.smoothSlabDepth()));
                        candidates.put(key, new Trim(x, column.ground(), z, above));
                        if (y == floor) {
                            grounded.add(key);
                        }
                    }
                }
            }
        }
        TrunkSmoother.applyRoots(grid, clearance, settings, budget, availability, grounded::contains);
        List<Trim> trims = new ArrayList<>();
        candidates.forEach((key, trim) -> {
            if (grid.get(trim.x(), trim.y(), trim.z()) != null) {
                cells.add(key);
                trims.add(trim);
            }
        });
        return trims;
    }

    /**
     * How far a column's middle lies inside the nearest root's true surface; negative outside every root.
     */
    private static double depthInside(List<SpinePoint> spine, int x, int z) {
        return spine.stream()
                .mapToDouble(at -> at.radius() - Math.hypot(x + 0.5 - at.x(), z + 0.5 - at.z()))
                .max().orElse(0);
    }

    /**
     * The layer of the block that rests on the ground in this column.
     */
    private static int surface(GroundPlane ground, int x, int z) {
        return (int) Math.floor(ground.heightAt(x + 0.5, z + 0.5) + 1e-9);
    }
}
