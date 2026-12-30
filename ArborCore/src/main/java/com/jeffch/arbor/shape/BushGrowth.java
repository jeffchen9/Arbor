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
import com.jeffch.arbor.foliage.DensityGenerator;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.preset.BushSettings;
import com.jeffch.arbor.preset.PlantLayer;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.WeightedBlocks;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Grows bushes. A colony spreads from one column to its neighbors, cheapest first: uneven soil makes its edge ragged,
 * steps in the ground slow or stop it, and runners start new clumps a little way off.
 */
public final class BushGrowth {
    /**
     * The height of ground nothing can grow on.
     */
    public static final int NONE = Integer.MIN_VALUE;
    private static final double TWIG_RADIUS = 0.12;
    private static final double FINE_RADIUS = 0.04;
    private static final double BARE_WOOD = 0.25;
    private static final double SMALL_BRANCHES = 0.35;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private BushGrowth() {
    }

    /**
     * The furthest a colony can reach from where it started.
     */
    public static int reach(BushSettings bush) {
        return (int) Math.ceil(bush.size() * (1.5 + 1.1 * bush.sprawl())) + 4;
    }

    /**
     * The columns one colony covers.
     *
     * @param bush   What grows.
     * @param seed   Picks this colony.
     * @param x      Column it starts in.
     * @param z      Column it starts in.
     * @param ground Height of the ground, or {@link #NONE}.
     */
    public static List<Cell> spread(BushSettings bush, long seed, int x, int z, Ground ground) {
        if (ground.heightAt(x, z) == NONE) {
            return List.of();
        }
        double step = 0.75 + 0.4 * bush.sprawl();
        // The time an average step takes, times how far to go: about the size in blocks, further the more it sprawls.
        double budget = step * bush.size() * (0.8 + 0.4 * bush.sprawl());
        int reach = reach(bush);
        Queue<Front> fronts = new PriorityQueue<>(Comparator.comparingDouble(Front::time).thenComparingInt(Front::x)
                .thenComparingInt(Front::z));
        Set<Long> settled = new HashSet<>();
        List<Cell> cells = new ArrayList<>();
        fronts.add(new Front(x, z, 0));
        while (!fronts.isEmpty()) {
            Front front = fronts.poll();
            if (!settled.add(ShapeGrid.key(front.x(), 0, front.z()))) {
                continue;
            }
            cells.add(new Cell(front.x(), front.z(), Math.min(1, front.time() / budget)));
            int here = ground.heightAt(front.x(), front.z());
            for (int[] side : SIDES) {
                int nx = front.x() + side[0];
                int nz = front.z() + side[1];
                int height = ground.heightAt(nx, nz);
                if (height == NONE || Math.abs(height - here) > 2) {
                    continue;
                }
                double soil = roll(seed, "soil", nx, nz);
                double cost = 0.5 + soil * (0.5 + 0.8 * bush.sprawl());
                // A step up or down takes longer to cross, a two-block one much longer.
                cost *= 1 + Math.abs(height - here) * Math.abs(height - here) * 0.75;
                cost /= 0.3 + ground.suits(nx, nz);
                add(fronts, new Front(nx, nz, front.time() + cost), budget, x, z, reach);
            }
            if (roll(seed, "runner", front.x(), front.z()) < 0.04 * bush.sprawl()) {
                double angle = 2 * Math.PI * roll(seed, "runner-angle", front.x(), front.z());
                int length = 2 + (int) (3 * roll(seed, "runner-length", front.x(), front.z()));
                int nx = front.x() + (int) Math.round(length * Math.cos(angle));
                int nz = front.z() + (int) Math.round(length * Math.sin(angle));
                int height = ground.heightAt(nx, nz);
                if (height != NONE && Math.abs(height - here) <= 2) {
                    add(fronts, new Front(nx, nz, front.time() + step / (0.3 + ground.suits(nx, nz))), budget, x, z, reach);
                }
            }
        }
        return cells;
    }

    private static void add(Queue<Front> fronts, Front front, double budget, int x, int z, int reach) {
        if (front.time() <= budget && Math.hypot(front.x() - x, front.z() - z) <= reach) {
            fronts.add(front);
        }
    }

    /**
     * The blocks of one colony: twigs that shape where the leaves grow as a tree's branches do, a few fences and gates
     * low among them, and the plant layers filling the rest, on the ground and on top of the wood and leaves. A preset
     * in survival mode grows only what lasts there: a log in each clump of leaves instead of fences, and whole plants on
     * the ground. Heights are those of the ground; x and z count from {@code (x, z)}, so far-off colonies still fit a grid.
     *
     * @param preset A bush preset.
     * @param seed   Picks the colony.
     * @param cells  The columns {@link #spread} gave it.
     * @param ground Lowest free block of each column, or {@link #NONE}.
     */
    public static Built build(SpeciesPreset preset, long seed, List<Cell> cells, int x, int z, Ground ground) {
        BushSettings bush = Objects.requireNonNull(preset.tree().bush());
        boolean survival = preset.shapes().survival();
        ShapeGrid grid = new ShapeGrid();
        Set<Long> own = new HashSet<>();
        cells.forEach(cell -> own.add(ShapeGrid.key(cell.x() - x, 0, cell.z() - z)));
        List<Branch> branches = new ArrayList<>();
        List<Cell> clumps = new ArrayList<>();
        for (Cell cell : cells) {
            // The older middle of a colony is where the woody growth is.
            if (cell.age() < 0.8 && roll(seed, "clump", cell.x(), cell.z()) < bush.branches() && clumps.stream()
                    .noneMatch(other -> Math.max(Math.abs(other.x() - cell.x()), Math.abs(other.z() - cell.z())) <= 1)) {
                clumps.add(cell);
                // With no leaves to shape, a twig would only show as more wood.
                if (!preset.leaves().isEmpty()) {
                    twigs(branches, bush, seed, cell, x, z, ground);
                }
                if (!survival && inside(own, cell.x() - x, cell.z() - z)
                        && roll(seed, "wood", cell.x(), cell.z()) < bush.fences()) {
                    wood(branches, seed, cell, x, z, own, ground);
                }
            }
        }
        Skeleton skeleton = new Skeleton(bush.height(), branches);
        GenerationBudget budget = new GenerationBudget();
        ShapeAvailability availability = ShapeAvailability.of(TreeBlocks.pick(preset.blocks(), seed));
        DensityField density = DensityGenerator.generate(skeleton, preset, seed, budget);
        if (!survival) {
            WoodVoxelizer.apply(skeleton, preset, seed, grid, budget, null, availability);
        }
        if (!survival && availability.gate()) {
            for (Cell cell : cells) {
                smallBranch(grid, seed, cell, x, z, own, ground.heightAt(cell.x(), cell.z()));
            }
        }
        LeafVoxelizer.apply(density, preset.shapes(), seed, grid, budget, availability);
        // Leaves stay between the ground and the bush's height, over its own columns.
        grid.removeIf((gx, gy, gz) -> {
            int free = ground.heightAt(gx + x, gz + z);
            return free == NONE || gy < free || gy >= free + bush.height() || !own.contains(ShapeGrid.key(gx, 0, gz));
        });
        if (survival) {
            clumps.forEach(cell -> heart(grid, bush, seed, cell, x, z, own, ground));
            SurvivalBlocks.keepLastingLeaves(grid);
        }
        List<PlantLayer> layers = preset.plantLayers().stream().filter(layer -> layer.enabled()
                && TreeRandom.forPath(seed, "layer/" + layer.name()).nextDouble() < layer.treeChance()).toList();
        for (Cell cell : cells) {
            cover(grid, layers, bush, seed, cell, x, z, ground.heightAt(cell.x(), cell.z()), survival);
        }
        dropFloating(grid, (gx, gz) -> ground.heightAt(gx + x, gz + z));
        FenceConnections.reachNeighbors(grid);
        PlantLayerPlacer.faceVines(density, seed, grid);
        return new Built(grid, skeleton, density);
    }

    /**
     * Removes the pieces that nothing joins to the ground, such as a lone leaf off the end of a twig.
     *
     * @param ground Lowest free block of each of the grid's columns.
     */
    public static void dropFloating(ShapeGrid grid, Ground ground) {
        List<int[]> grounded = new ArrayList<>();
        grid.forEachSorted((x, y, z, shape) -> {
            if (y == ground.heightAt(x, z)) {
                grounded.add(new int[]{x, y, z});
            }
        });
        DetachedBlocks.keepConnected(grid, grounded);
    }

    /**
     * Puts a log at the foot of a clump for its leaves to live on, unless none grew against it, and hides it in more.
     */
    private static void heart(ShapeGrid grid, BushSettings bush, long seed, Cell cell, int originX, int originZ,
                              Set<Long> own, Ground ground) {
        int x = cell.x() - originX;
        int y = ground.heightAt(cell.x(), cell.z());
        int z = cell.z() - originZ;
        if (grid.get(x, y + 1, z) instanceof Shape.Leaves
                || Arrays.stream(SIDES).anyMatch(side -> grid.get(x + side[0], y, z + side[1]) instanceof Shape.Leaves)) {
            grid.put(x, y, z, new Shape.FullBlock(GrainAxis.Y));
            if (bush.height() > 1) {
                grid.put(x, y + 1, z, new Shape.Leaves());
            }
            for (int[] side : SIDES) {
                int gx = cell.x() + side[0];
                int gz = cell.z() + side[1];
                if (own.contains(ShapeGrid.key(gx - originX, 0, gz - originZ)) && ground.heightAt(gx, gz) == y
                        && roll(seed, "around", gx, gz) < 0.75) {
                    grid.put(gx - originX, y, gz - originZ, new Shape.Leaves());
                }
            }
        }
    }

    /**
     * The wood of one clump, on the ground among the plants: a single post, or a level run of two or three blocks that
     * may turn a corner.
     */
    private static void wood(List<Branch> branches, long seed, Cell cell, int x, int z, Set<Long> own, Ground ground) {
        String id = "stem/" + cell.x() + "/" + cell.z();
        TreeRandom random = TreeRandom.forPath(seed, id);
        int y = ground.heightAt(cell.x(), cell.z());
        int[] at = {cell.x() - x, y, cell.z() - z};
        List<int[]> points = new ArrayList<>(List.of(at));
        int more = random.nextDouble() < 0.5 ? 0 : random.nextDouble() < 0.5 ? 1 : 2;
        Direction way = Direction.values()[(int) (random.nextDouble() * 4)];
        for (int step = 0; step < more; step++) {
            if (step > 0 && random.nextDouble() < 0.4) {
                way = random.nextDouble() < 0.5 ? way.clockwise() : way.counterClockwise();
            }
            at = new int[]{at[0] + way.dx(), y, at[2] + way.dz()};
            if (!inside(own, at[0], at[2]) || ground.heightAt(at[0] + x, at[2] + z) != y) {
                break;
            }
            points.add(at);
        }
        branches.add(branch(id, points));
    }

    /**
     * Sometimes puts an open gate beside a fence, for a small branch off it: the fence's arm meets the gate's post, and
     * the gate's two thin sides fork out into the plants.
     */
    private static void smallBranch(ShapeGrid grid, long seed, Cell cell, int x, int z, Set<Long> own, int y) {
        int gx = cell.x() - x;
        int gz = cell.z() - z;
        if (grid.get(gx, y, gz) != null || !inside(own, gx, gz)) {
            return;
        }
        for (Direction side : Direction.values()) {
            if (grid.get(gx + side.dx(), y, gz + side.dz()) instanceof Shape.Fence) {
                if (roll(seed, "small-branch", cell.x(), cell.z()) < SMALL_BRANCHES) {
                    boolean left = roll(seed, "small-branch-way", cell.x(), cell.z()) < 0.5;
                    grid.put(gx, y, gz, new Shape.FenceGate(left ? side.counterClockwise() : side.clockwise(), true,
                            false));
                }
                return;
            }
        }
    }

    /**
     * Whether a colony covers the columns on all four sides of one of its own, so wood there has foliage around it.
     */
    private static boolean inside(Set<Long> own, int x, int z) {
        return own.contains(ShapeGrid.key(x, 0, z))
                && Arrays.stream(SIDES).allMatch(side -> own.contains(ShapeGrid.key(x + side[0], 0, z + side[1])));
    }

    /**
     * Twigs too fine to show as blocks, spreading up and out from one spot. They are what the leaves grow around.
     */
    private static void twigs(List<Branch> branches, BushSettings bush, long seed, Cell cell, int x, int z,
                              Ground ground) {
        String id = "twig/" + cell.x() + "/" + cell.z();
        TreeRandom random = TreeRandom.forPath(seed, id);
        double base = ground.heightAt(cell.x(), cell.z()) + 0.2;
        Vector3d foot = new Vector3d(cell.x() - x + 0.5, base, cell.z() - z + 0.5);
        int count = 3 + (int) (random.nextDouble() * 3);
        for (int twig = 0; twig < count; twig++) {
            double angle = 2 * Math.PI * (twig + random.nextDouble()) / count;
            double out = 0.8 + random.nextDouble() * 1.4;
            Vector3d tip = new Vector3d(foot.x() + Math.cos(angle) * out,
                    base + random.nextDouble() * (bush.height() - 0.5), foot.z() + Math.sin(angle) * out);
            branches.add(new Branch(0, "trunk", id + "/" + twig, "", 0,
                    List.of(new Node(foot, FINE_RADIUS), new Node(tip, FINE_RADIUS))));
        }
    }

    /**
     * A thin branch through the middle of each of the given blocks, fine enough to voxelize as fences.
     */
    private static Branch branch(String id, List<int[]> points) {
        List<Node> nodes = new ArrayList<>();
        // A foot inside the first block gives a single post the length it needs to be drawn.
        int[] first = points.get(0);
        nodes.add(new Node(new Vector3d(first[0] + 0.5, first[1] + 0.2, first[2] + 0.5), TWIG_RADIUS));
        points.forEach(p -> nodes.add(new Node(new Vector3d(p[0] + 0.5, p[1] + 0.5, p[2] + 0.5), TWIG_RADIUS)));
        return new Branch(0, "trunk", id, "", 0, nodes);
    }

    public record Built(ShapeGrid grid, Skeleton skeleton, DensityField density) {
    }

    /**
     * Plants one column: on the ground, and on any wood or leaves in it. Wood is the middle of the foliage, so the
     * ground beside it always gets a plant, and so do most of its tops.
     *
     * @param free     Lowest free block of the column.
     * @param survival Whether to plant only what the game would let stand: whole plants, on the ground.
     */
    private static void cover(ShapeGrid grid, List<PlantLayer> layers, BushSettings bush, long seed, Cell cell, int x,
                              int z, int free, boolean survival) {
        int gx = cell.x() - x;
        int gz = cell.z() - z;
        // Plants may stand one above the wood and leaves, up to three blocks in all.
        int top = free + (survival ? 1 : Math.min(3, bush.height() + 1));
        for (int y = free; y < top; y++) {
            Shape below = grid.get(gx, y - 1, gz);
            boolean onGround = y == free;
            if (grid.get(gx, y, gz) != null || !onGround && (below == null || below instanceof Shape.Plant)) {
                continue;
            }
            boolean onWood = !onGround && isWood(below);
            if (onWood && roll(seed, "bare", cell.x(), cell.z()) < BARE_WOOD) {
                continue;
            }
            String level = onGround ? "" : "/" + (y - free);
            List<PlantLayer> fitting = new ArrayList<>();
            boolean planted = false;
            for (PlantLayer layer : layers) {
                List<Shape> stack = stack(layer, seed, cell, level, survival);
                if (!fits(grid, stack, gx, y, gz, onGround ? Integer.MAX_VALUE : top)) {
                    continue;
                }
                fitting.add(layer);
                if (roll(seed, "cover/" + layer.name() + level, cell.x(), cell.z())
                        < layer.chance() * bush.coverage() * (1 - 0.35 * cell.age())) {
                    put(grid, stack, gx, y, gz);
                    planted = true;
                    break;
                }
            }
            boolean wanted = onWood || onGround && Arrays.stream(SIDES)
                    .anyMatch(side -> isWood(grid.get(gx + side[0], free, gz + side[1])));
            double chances = fitting.stream().mapToDouble(PlantLayer::chance).sum();
            if (planted || !wanted || bush.coverage() == 0 || chances == 0) {
                continue;
            }
            double pick = roll(seed, "beside-wood" + level, cell.x(), cell.z()) * chances;
            int index = 0;
            while (index < fitting.size() - 1 && pick >= fitting.get(index).chance()) {
                pick -= fitting.get(index++).chance();
            }
            put(grid, stack(fitting.get(index), seed, cell, level, survival), gx, y, gz);
        }
    }

    private static boolean isWood(@Nullable Shape shape) {
        return shape instanceof Shape.Fence || shape instanceof Shape.FenceGate;
    }

    /**
     * One of a layer's plants, the same way a tree's layers do, with whatever goes on top of it, from the bottom up.
     *
     * @param level Tells apart the places in one column that can hold a plant.
     * @param whole Whether two-block plants keep both halves and nothing goes on top.
     */
    static List<Shape> stack(PlantLayer layer, long seed, Cell cell, String level,
                                     boolean whole) {
        String block = layer.blocks().pick(roll(seed, "plant/" + layer.name() + level, cell.x(), cell.z()));
        List<Shape> stack = new ArrayList<>();
        if (!PlantLayerPlacer.isTwoBlock(block)) {
            stack.add(new Shape.Plant(block, PlantHalf.SINGLE));
        } else if (whole || layer.doubleHalf() == PlantLayer.DoubleHalf.BOTH) {
            stack.add(new Shape.Plant(block, PlantHalf.LOWER));
            stack.add(new Shape.Plant(block, PlantHalf.UPPER));
        } else {
            stack.add(new Shape.Plant(block,
                    layer.doubleHalf() == PlantLayer.DoubleHalf.TOP ? PlantHalf.UPPER : PlantHalf.LOWER));
        }
        String cap = layer.onTop().pick(roll(seed, "cap/" + layer.name() + level, cell.x(), cell.z()));
        if (!whole && !cap.equals(WeightedBlocks.OFF)) {
            stack.add(new Shape.Plant(cap, PlantHalf.SINGLE));
        }
        return stack;
    }

    private static boolean fits(ShapeGrid grid, List<Shape> stack, int x, int y, int z, int top) {
        for (int i = 0; i < stack.size(); i++) {
            if (y + i >= top || grid.get(x, y + i, z) != null) {
                return false;
            }
        }
        return true;
    }

    private static void put(ShapeGrid grid, List<Shape> stack, int x, int y, int z) {
        for (int i = 0; i < stack.size(); i++) {
            grid.put(x, y + i, z, stack.get(i));
        }
    }

    private static double roll(long seed, String what, int x, int z) {
        return TreeRandom.forPath(seed, what + "/" + x + "/" + z).nextDouble();
    }

    @FunctionalInterface
    public interface Ground {
        int heightAt(int x, int z);

        /**
         * How well a column suits bushes, from 0 to 1. Average ground is 0.7, which they cross at their usual pace.
         */
        default double suits(int x, int z) {
            return 0.7;
        }
    }

    /**
     * One covered column.
     *
     * @param age 0 where the colony started, 1 at its newest edge.
     */
    public record Cell(int x, int z, double age) {
    }

    private record Front(int x, int z, double time) {
    }
}
