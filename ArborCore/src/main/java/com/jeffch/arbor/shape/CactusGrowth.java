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
import com.jeffch.arbor.preset.CactusSettings;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.PlantLayer;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Grows cacti block by block. Every stem and arm is a path of blocks that meet face to face, or edge to edge where
 * {@link CactusSettings#diagonal()} leaves a corner out. Parts may stand side by side,
 * but never in each other's blocks.
 */
public final class CactusGrowth {
    /**
     * As a cut end, so the block is the one chosen for the body and not the wood made from it.
     */
    private static final Shape BODY = new Shape.FullBlock(GrainAxis.Y, true);
    private static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
    /**
     * Places tried for a stem or arm before it is left out.
     */
    private static final int TRIES = 12;

    private final CactusSettings cactus;
    private final long seed;
    private final GroundPlane plane;
    private final BushGrowth.Ground ground;
    private final ShapeGrid grid = new ShapeGrid();
    private final List<Branch> branches = new ArrayList<>();
    /**
     * The blocks of each stem, arm and offshoot, from its foot to its tip.
     */
    private final List<List<int[]>> parts = new ArrayList<>();
    private final List<int[]> feet = new ArrayList<>();

    private CactusGrowth(CactusSettings cactus, long seed, GroundPlane plane, BushGrowth.Ground ground) {
        this.cactus = cactus;
        this.seed = seed;
        this.plane = plane;
        this.ground = ground;
    }

    /**
     * @param preset A cactus preset, on the plane its {@code tree} gives.
     * @param ground Lowest free block of each column, or {@link BushGrowth#NONE} where nothing can stand.
     */
    public static Built build(SpeciesPreset preset, long seed, BushGrowth.Ground ground) {
        CactusGrowth growth = new CactusGrowth(Objects.requireNonNull(preset.tree().cactus()), seed,
                preset.tree().ground(), ground);
        growth.stems();
        growth.plants(preset.plantLayers());
        return new Built(growth.grid, new Skeleton(growth.cactus.height(), growth.branches));
    }

    /**
     * Gives the wall and fence blocks of a body their arms toward the blocks beside them, and toward the next block
     * of the same stem or arm where it steps diagonally.
     *
     * @param built  A cactus; its grid is updated in place.
     * @param blocks Blocks chosen for its body.
     */
    public static void joinThinBlocks(Built built, TreeBlocks blocks) {
        ShapeGrid grid = built.grid();
        BlockResolver.Cached states = new BlockResolver.Cached(blocks);
        Map<Long, String> thin = new LinkedHashMap<>();
        grid.forEachSorted((x, y, z, shape) -> {
            String name = shape == BODY ? states.at(shape, x, y, z) : null;
            if (name != null && Shape.Plant.isThin(TreeBlocks.stateless(name))) {
                thin.put(ShapeGrid.key(x, y, z), name);
            }
        });
        if (thin.isEmpty()) {
            return;
        }
        Map<Long, Set<Direction>> steps = new HashMap<>();
        for (Branch branch : built.skeleton().branches()) {
            // The first node of a stem is its spot on the ground, not a block.
            for (int i = branch.level() == 0 ? 2 : 1; i < branch.nodes().size(); i++) {
                Vector3d from = branch.nodes().get(i - 1).position();
                Vector3d to = branch.nodes().get(i).position();
                for (Direction side : Direction.values()) {
                    if (side.dx() == Math.round(to.x() - from.x()) && side.dz() == Math.round(to.z() - from.z())) {
                        steps.computeIfAbsent(key(from), at -> EnumSet.noneOf(Direction.class)).add(side);
                        steps.computeIfAbsent(key(to), at -> EnumSet.noneOf(Direction.class)).add(side.opposite());
                    }
                }
            }
        }
        ShapeGrid body = new ShapeGrid();
        grid.forEachSorted((x, y, z, shape) -> {
            if (shape == BODY) {
                long key = ShapeGrid.key(x, y, z);
                String name = thin.get(key);
                body.put(x, y, z, name == null ? BODY : joined(grid, TreeBlocks.stateless(name).endsWith("_wall"),
                        steps.getOrDefault(key, Set.of()), x, y, z));
            }
        });
        WallResolver.apply(body);
        thin.forEach((key, name) -> {
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            grid.put(x, y, z, new Shape.Plant(BlockResolver.render(body.get(x, y, z), name), PlantHalf.FULL));
        });
    }

    private static long key(Vector3d at) {
        return ShapeGrid.key((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()));
    }

    /**
     * A wall or fence with an arm toward each body block beside it and on the given sides.
     */
    private static Shape joined(ShapeGrid grid, boolean isWall, Set<Direction> sides, int x, int y, int z) {
        Shape.Wall wall = new Shape.Wall(true, WallSide.NONE, WallSide.NONE, WallSide.NONE, WallSide.NONE);
        Shape.Fence fence = new Shape.Fence(false, false, false, false);
        for (Direction side : Direction.values()) {
            if (sides.contains(side) || grid.get(x + side.dx(), y, z + side.dz()) == BODY) {
                wall = WallBridges.withArm(wall, side);
                fence = FenceConnections.withArm(fence, side, true);
            }
        }
        return isWall ? wall : fence;
    }

    private void stems() {
        double size = 1 - cactus.heightVariance() * TreeRandom.forPath(seed, "cactus").nextDouble();
        for (int i = 0; i < cactus.stems(); i++) {
            TreeRandom random = TreeRandom.forPath(seed, "stem/" + i);
            double angle = 0;
            int x = 0;
            int z = 0;
            // The first stem of several stands anywhere in the spread too; a stem with no room moves further out.
            for (int step = 0; cactus.stems() > 1 && (step == 0 || crowded(x, z)); step++) {
                angle = random.range(0, 2 * Math.PI);
                double out = (cactus.stemSpread() + step / (double) TRIES) * Math.sqrt(random.nextDouble());
                x = (int) Math.round(out * StrictMath.cos(angle));
                z = (int) Math.round(out * StrictMath.sin(angle));
            }
            if (cactus.stems() == 1) {
                angle = random.range(0, 2 * Math.PI);
            }
            int floor = ground.heightAt(x, z);
            if (floor == BushGrowth.NONE) {
                continue;
            }
            int height = Math.max(Math.min(2, cactus.height()), (int) Math.round(cactus.height() * size
                    * (cactus.stems() == 1 ? 1 : 1 - cactus.heightVariance() * random.nextDouble())));
            double slant = StrictMath.tan(StrictMath.toRadians(cactus.lean() * random.nextDouble()));
            List<int[]> path = new ArrayList<>(List.of(new int[]{x, floor, z}));
            for (int up = 1; up < height; up++) {
                // It moves over a block at a time, so the stem stays joined face to face.
                walk(path, x + (int) Math.round(up * slant * StrictMath.cos(angle)), floor + up - 1,
                        z + (int) Math.round(up * slant * StrictMath.sin(angle)));
                int[] last = path.getLast();
                walk(path, last[0], floor + up, last[2]);
            }
            cutCorners(path);
            if (!path.stream().allMatch(this::clear)) {
                continue;
            }
            feet.add(new int[]{x, floor, z});
            String id = "stem." + i;
            add(0, "stem", id, null, 0, path);
            arms(id, path, floor, height);
        }
    }

    private void arms(String parent, List<int[]> stem, int floor, int height) {
        int most = cactus.arms();
        int count = (int) Math.round(most * TreeRandom.forPath(seed, parent + "/arms").range(0.4, 1));
        int turn = (int) (4 * TreeRandom.forPath(seed, parent + "/turn").nextDouble());
        for (int i = 0; i < count; i++) {
            String id = parent + "/arm." + i;
            TreeRandom random = TreeRandom.forPath(seed, id);
            // Shared out up the stem, in turn around it.
            double place = cactus.armsFrom() + (cactus.armsTo() - cactus.armsFrom()) * (i + random.nextDouble()) / count;
            int from = floor + Math.max(1, (int) Math.round(place * (height - 1)));
            int tip = floor + (int) Math.floor(height * cactus.armRise() * random.range(0.75, 1)) - 1;
            boolean droops = random.chance(cactus.droop());
            // Mostly the full gap, now and then a tighter one.
            int gap = (int) Math.round(cactus.armReach() * random.range(0.35, 1));
            for (int step = 0; step < TRIES; step++) {
                List<int[]> path = arm(stem, from, tip, (turn + i + step) % 4, gap + step / 4,
                        droops, random);
                if (path != null) {
                    add(1, "arm", id, parent, place, path);
                    if (random.chance(cactus.offshoots())) {
                        offshoot(id, path, random);
                    }
                    break;
                }
            }
        }
    }

    private void offshoot(String parent, List<int[]> arm, TreeRandom random) {
        int[] tip = arm.getLast();
        int rise = 0;
        while (rise < arm.size() - 1 && arm.get(arm.size() - 2 - rise)[1] < tip[1] - rise) {
            rise++;
        }
        int from = tip[1] - rise + 1 + (int) (random.nextDouble() * Math.max(0, rise - 3));
        int turn = (int) (4 * random.nextDouble());
        for (int step = 0; step < 4; step++) {
            List<int[]> path = arm(arm, from, tip[1] - (int) (2 * random.nextDouble()), (turn + step) % 4, cactus.armReach(), false, random);
            if (path != null) {
                add(2, "offshoot", parent + "/offshoot.0", parent, 0.5, path);
                return;
            }
        }
    }

    /**
     * The blocks of an arm from beside its parent to its tip, or null when it has no room or would be too short.
     *
     * @param parent Blocks it may start from.
     * @param from   Height it leaves its parent at.
     * @param tip    Height of its last block.
     * @param side   Which way it leaves.
     * @param gap    Clear blocks between it and its parent.
     */
    private @Nullable List<int[]> arm(List<int[]> parent, int from, int tip, int side, int gap, boolean droops,
                                      TreeRandom random) {
        int dx = SIDES[side][0];
        int dz = SIDES[side][1];
        int aside = (int) Math.round(random.range(-1, 1) * 0.8);
        int drop = 1 + (int) (3 * random.nextDouble());
        int[] start = parent.stream().filter(block -> block[1] == from).findFirst().orElse(null);
        if (start == null || tip < from + 1) {
            return null;
        }
        List<int[]> path = new ArrayList<>(List.of(new int[]{start[0] + dx, from, start[2] + dz}));
        int x = start[0] + dx * (gap + 1);
        int z = start[2] + dz * (gap + 1);
        walk(path, x, from, z);
        walk(path, x + dz * aside, from, z + dx * aside);
        if (droops) {
            int[] end = path.getLast();
            walk(path, end[0], from - drop, end[2]);
            walk(path, end[0] + 2 * dx, from - drop, end[2] + 2 * dz);
        }
        int[] end = path.getLast();
        walk(path, end[0], tip, end[2]);
        cutCorners(path);
        return path.stream().allMatch(block -> clear(block) && aboveGround(block)) ? path : null;
    }

    /**
     * Extends a path to a block, one face at a time: across first, then up or down.
     */
    private static void walk(List<int[]> path, int x, int y, int z) {
        int[] at = path.getLast().clone();
        int[] to = {x, y, z};
        for (int axis : new int[]{0, 2, 1}) {
            while (at[axis] != to[axis]) {
                at[axis] += Integer.signum(to[axis] - at[axis]);
                path.add(at.clone());
            }
        }
    }

    /**
     * Takes out some of the blocks where a path turns between across and up or down, so it steps diagonally there. Not
     * where it comes out of a hillside, which would leave the next block hovering beside the ground.
     */
    private void cutCorners(List<int[]> path) {
        for (int i = 1; i < path.size() - 1; i++) {
            int[] before = path.get(i - 1);
            int[] at = path.get(i);
            int[] after = path.get(i + 1);
            boolean corner = Math.abs(after[1] - before[1]) == 1
                    && Math.abs(after[0] - before[0]) + Math.abs(after[2] - before[2]) == 1;
            boolean buried = before[1] < ground.heightAt(before[0], before[2]);
            if (corner && !buried && TreeRandom.forPath(seed, "corner/" + at[0] + "/" + at[1] + "/" + at[2]).chance(cactus.diagonal())) {
                path.remove(i--);
            }
        }
    }

    private boolean aboveGround(int[] block) {
        int floor = ground.heightAt(block[0], block[2]);
        return floor == BushGrowth.NONE || block[1] > floor;
    }

    private boolean clear(int[] block) {
        return grid.get(block[0], block[1], block[2]) == null;
    }

    private boolean crowded(int x, int z) {
        return feet.stream().anyMatch(foot -> foot[0] == x && foot[2] == z);
    }

    private void add(int level, String name, String id, @Nullable String parent, double parentT, List<int[]> path) {
        path.forEach(block -> grid.put(block[0], block[1], block[2], BODY));
        List<Node> nodes = new ArrayList<>();
        int[] first = path.getFirst();
        if (level == 0) {
            // On the plane itself, which is where the paste point is measured from.
            nodes.add(new Node(new Vector3d(first[0] + 0.5, plane.heightAt(first[0] + 0.5, first[2] + 0.5), first[2] + 0.5), 0.5));
        }
        path.forEach(block -> nodes.add(new Node(new Vector3d(block[0] + 0.5, block[1] + 0.5, block[2] + 0.5), 0.5)));
        branches.add(new Branch(level, name, id, parent, parentT, nodes));
        parts.add(path);
    }

    /**
     * Flowers on the tips and sides.
     */
    private void plants(List<PlantLayer> layers) {
        for (PlantLayer layer : layers) {
            if (!layer.enabled() || TreeRandom.forPath(seed, "layer/" + layer.name()).nextDouble() >= layer.treeChance()) {
                continue;
            }
            if (layer.side() == PlantLayer.Side.TOP) {
                for (List<int[]> part : parts) {
                    int[] tip = part.getLast();
                    plant(layer, tip[0], tip[1] + 1, tip[2]);
                }
            } else {
                parts.forEach(part -> sideFlowers(layer, part));
            }
        }
    }

    /**
     * Amethyst buds and other blocks that hold on to a side, between the layer's heights along one stem or arm.
     */
    private void sideFlowers(PlantLayer layer, List<int[]> part) {
        for (int i = 0; i < part.size(); i++) {
            double along = i / (double) Math.max(1, part.size() - 1);
            if (along < layer.minHeight() || along > layer.maxHeight()) {
                continue;
            }
            int[] block = part.get(i);
            for (Direction out : Direction.values()) {
                int x = block[0] + out.dx();
                int y = block[1];
                int z = block[2] + out.dz();
                TreeRandom random = TreeRandom.forPath(seed, "side/" + layer.name() + "/" + x + "/" + y + "/" + z + "/" + out);
                int floor = ground.heightAt(x, z);
                if (random.chance(layer.chance()) && grid.get(x, y, z) == null && (floor == BushGrowth.NONE || y >= floor)) {
                    String flower = Growths.turned(layer.blocks().pick(random.nextDouble()), out.ordinal(), random.nextDouble());
                    grid.put(x, y, z, new Shape.Plant(flower, PlantHalf.SINGLE));
                }
            }
        }
    }

    private void plant(PlantLayer layer, int x, int y, int z) {
        if (TreeRandom.forPath(seed, "plant/" + layer.name() + "/" + x + "/" + y + "/" + z).nextDouble() >= layer.chance()) {
            return;
        }
        List<Shape> stack = BushGrowth.stack(layer, seed, new BushGrowth.Cell(x, z, 0), "/" + y, false);
        for (int i = 0; i < stack.size(); i++) {
            if (grid.get(x, y + i, z) != null) {
                return;
            }
        }
        for (int i = 0; i < stack.size(); i++) {
            grid.put(x, y + i, z, stack.get(i));
        }
    }

    public record Built(ShapeGrid grid, Skeleton skeleton) {
    }
}
