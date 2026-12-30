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

package com.jeffch.arbor.scene;

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.shape.Growths;
import com.jeffch.arbor.shape.PlantHalf;
import com.jeffch.arbor.shape.Shape;
import com.jeffch.arbor.shape.ShapeGrid;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.IntStream;

/**
 * Shade worked out from a grown forest's blocks. The light reaching each leaf is part sun and part sky. The sun term is
 * averaged over a day's arc of sun positions around the scene's sun heading, each behind its own hill horizon; the
 * sky term over a spread of rays within {@value #SKY_CONE} degrees of straight up. Light fades through blocks by the
 * Beer-Lambert law, by how far a ray runs inside each block and how dense that kind of block is ({@link Medium}): a
 * log is nearly opaque, a leaf block lets some light through and less at the dense heart of a crown than at its
 * edge, and grass, ferns and vines let most through. A ray leaving the stand through a side, below its top, is dimmed
 * as if the forest went on, since the scene is a piece of a larger one. Leaves left in too little light fall away,
 * except the top leaf of each column of a tree, and then leaves left hanging with no way back to wood, so a dense
 * stand keeps a lit canopy on top over bare trunks and dead twigs.
 */
public final class ForestShade {
    /**
     * Share of a leaf's light that comes from the sun; the rest is skylight.
     */
    static final double DIRECT = 0.4;
    /**
     * Widest angle from straight up of the sky rays, in degrees.
     */
    static final double SKY_CONE = 60;
    /**
     * Light below which every leaf falls at full shade: what shade-tolerant foliage needs to live. Less shade lowers
     * the line by {@link #SHADE_RANGE}, so slight shade takes only the darkest leaves.
     */
    static final double TOLERANCE = 0.25;
    /**
     * How far the line drops from full shade to none, as optical depth: each step down in shade lowers the light a leaf
     * needs by the same factor, so slight shade takes only the most deeply buried leaves.
     */
    static final double SHADE_RANGE = 5;
    /**
     * The sun's positions over the day, in degrees of heading either side of the scene's sun heading. The sun sinks
     * toward the ends of the arc.
     */
    static final double[] DAY_ARC = {-60, -30, 0, 30, 60};
    /**
     * Lowest the sun is taken to stand over the day, in degrees.
     */
    private static final double LOWEST_SUN = 5;
    /**
     * Optical depth past which a ray stops counting: under 0.1% of its light is left, below any line shade draws.
     */
    private static final double OPAQUE = Math.log(1000);
    /**
     * Densities are stored per block as this many steps per unit of optical depth, in one unsigned byte.
     */
    private static final double DENSITY_STEPS = 64;
    /**
     * How dense a leaf block with no leafy neighbours is, as a share of a leaf block deep inside a crown.
     */
    private static final double EDGE_LEAF = 0.5;
    /**
     * The sky rays: straight up, then rings at a half and the whole of the cone, turned against each other.
     */
    private static final Vector3d[] SKY = skyRays();

    private ForestShade() {
    }

    /**
     * The sky rays, each a unit vector.
     */
    private static Vector3d[] skyRays() {
        List<Vector3d> rays = new ArrayList<>();
        rays.add(Vector3d.UP);
        double[] tilts = {SKY_CONE / 2, SKY_CONE};
        for (int ring = 0; ring < tilts.length; ring++) {
            for (int k = 0; k < 6; k++) {
                rays.add(direction(k * 60 + ring * 30, 90 - tilts[ring]));
            }
        }
        return rays.toArray(Vector3d[]::new);
    }

    /**
     * The rays of {@link Sunlight}: the sun over its day's arc, weighted by how high it stands and together {@value #DIRECT}
     * of the light, then the sky rays sharing the rest.
     */
    static Ray[] rays(double heading, double elevation) {
        double noon = Math.clamp(elevation, LOWEST_SUN, 90);
        Vector3d[] suns = new Vector3d[DAY_ARC.length];
        double total = 0;
        for (int i = 0; i < suns.length; i++) {
            double height = Math.max(LOWEST_SUN, noon * StrictMath.cos(StrictMath.toRadians(DAY_ARC[i])));
            suns[i] = direction(heading + DAY_ARC[i], height);
            total += suns[i].y();
        }
        List<Ray> rays = new ArrayList<>();
        for (Vector3d sun : suns) {
            rays.add(new Ray(sun, DIRECT * sun.y() / total));
        }
        for (Vector3d sky : SKY) {
            rays.add(new Ray(sky, (1 - DIRECT) / SKY.length));
        }
        return rays.toArray(Ray[]::new);
    }

    /**
     * A unit vector toward a heading and elevation.
     *
     * @param heading   Degrees about the vertical, 0 toward +x and 90 toward +z.
     * @param elevation Degrees above the horizon.
     */
    static Vector3d direction(double heading, double elevation) {
        double h = StrictMath.toRadians(heading);
        double e = StrictMath.toRadians(elevation);
        double flat = StrictMath.cos(e);
        return new Vector3d(flat * StrictMath.cos(h), StrictMath.sin(e), flat * StrictMath.sin(h));
    }

    /**
     * Removes the leaves and leafy plants of every tree that too little light reaches: at full shade every leaf below
     * {@value #TOLERANCE}, at less shade a lower line ({@link #line}). The top leaf of each column of a tree always stays.
     * Both halves of a tall plant go together, and then leaves left with no way back to wood.
     *
     * @param trees     The grown trees, changed in place.
     * @param offsets   Each tree's move into the scene.
     * @param terrain   The ground, whose hills cast shade too.
     * @param heading   Sun heading at midday, in degrees.
     * @param elevation Sun elevation at midday, in degrees.
     * @param shade     Shade strength, from 0 to 1.
     */
    static void apply(GeneratedTree[] trees, int[][] offsets, @Nullable Terrain terrain, double heading, double elevation,
                      double shade) {
        ShapeGrid[] grids = Arrays.stream(trees).map(GeneratedTree::shapes).toArray(ShapeGrid[]::new);
        Sunlight sunlight = new Sunlight(grids, offsets, terrain, heading, elevation);
        double line = line(shade);
        List<Set<Long>> fallen = IntStream.range(0, trees.length).parallel()
                .mapToObj(i -> fallen(grids[i], offsets[i], sunlight, line)).toList();
        IntStream.range(0, trees.length).parallel().forEach(i -> {
            Set<Long> gone = fallen.get(i);
            if (!gone.isEmpty()) {
                grids[i].removeIf((x, y, z) -> gone.contains(pack(x, y, z)));
                dropHanging(grids[i]);
            }
        });
    }

    /**
     * Shades one tree by the blocks of the trees around it, which are only read. Nothing beyond {@code reach} blocks
     * sideways dims a leaf, and a ray leaving the blocks given is not dimmed further, so the answer depends only on
     * what stands within that distance.
     *
     * @param tree      The tree, changed in place.
     * @param offset    Its move into the world.
     * @param others    The blocks of the trees around it.
     * @param offsets   Each one's move into the world.
     * @param reach     The farthest sideways distance that counts, in blocks.
     * @param tolerance The light a leaf needs at full shade.
     * @return The share of the tree's leaves and plants left.
     */
    static double apply(GeneratedTree tree, int[] offset, Blocks[] others, int[][] offsets, double heading,
                        double elevation, double shade, double reach, double tolerance) {
        Blocks[] grids = new Blocks[others.length + 1];
        int[][] moves = new int[others.length + 1][];
        moves[0] = offset;
        System.arraycopy(others, 0, grids, 1, others.length);
        System.arraycopy(offsets, 0, moves, 1, others.length);
        int[] before = {0};
        tree.shapes().forEachSorted((px, py, pz, shape) -> before[0] += foliage(shape) ? 1 : 0);
        if (before[0] == 0) {
            return 1;
        }
        grids[0] = new Blocks(tree.shapes());
        Set<Long> gone = fallen(tree.shapes(), offset, new Sunlight(grids, moves, 0, heading, elevation, reach), line(shade, tolerance));
        if (!gone.isEmpty()) {
            tree.shapes().removeIf((px, py, pz) -> gone.contains(pack(px, py, pz)));
            dropHanging(tree.shapes());
        }
        int[] after = {0};
        tree.shapes().forEachSorted((px, py, pz, shape) -> after[0] += foliage(shape) ? 1 : 0);
        return after[0] / (double) before[0];
    }

    /**
     * Grows a finished tree's moss, fungus and lichen, more of them where its own crown and any trees around it cast
     * shade.
     *
     * @param preset Preset it grew from; one whose tree already has its growths would get them twice.
     * @param buried Which cells of the tree's grid are under the ground.
     * @param light  Light where the tree stands.
     * @param offset The tree's move into the space the light is in.
     * @return The cells of fungus and lichen added, as {@link ShapeGrid#key}.
     */
    static Set<Long> grow(GeneratedTree tree, SpeciesPreset preset, ShapeGrid.VoxelTest buried, Sunlight light,
                          int[] offset) {
        return Growths.apply(tree.shapes(), preset.decorators(), tree.seed(), tree.roots().cells(), buried,
                (x, y, z) -> light.at(x + offset[0], y + offset[1], z + offset[2]));
    }

    /**
     * As above, for a tree standing alone under the usual sun.
     */
    public static void grow(GeneratedTree tree, SpeciesPreset preset) {
        int[] still = {0, 0, 0};
        grow(tree, preset, tree.ground()::buries, new Sunlight(new ShapeGrid[]{tree.shapes()}, new int[][]{still}, null,
                Woodland.Climate.CALM.sunHeading(), Woodland.Climate.CALM.sunElevation()), still);
    }

    /**
     * The light a leaf needs at a shade strength: {@value #TOLERANCE} at full shade, falling by a factor of e for each
     * 1 / {@value #SHADE_RANGE} of shade less. It rises with shade, so more shade never brings a leaf back.
     *
     * @param shade Shade strength, from 0 to 1.
     */
    static double line(double shade) {
        return line(shade, TOLERANCE);
    }

    /**
     * The light a leaf needs at a shade strength, given the light it needs at full shade.
     */
    static double line(double shade, double tolerance) {
        return tolerance * Math.exp(-SHADE_RANGE * (1 - Math.clamp(shade, 0, 1)));
    }

    /**
     * The leaves of one tree that fall, as packed local positions.
     *
     * @param shapes   The tree's blocks.
     * @param offset   Its move into the scene.
     * @param sunlight Light in the scene.
     * @param line     The light a leaf needs.
     */
    private static Set<Long> fallen(ShapeGrid shapes, int[] offset, Sunlight sunlight, double line) {
        Map<Long, Integer> tops = new HashMap<>();
        shapes.forEachSorted((x, y, z, shape) -> {
            if (foliage(shape)) {
                tops.merge(pack(x, 0, z), y, Math::max);
            }
        });
        Set<Long> gone = new HashSet<>();
        List<int[]> halves = new ArrayList<>();
        shapes.forEachSorted((x, y, z, shape) -> {
            if (!foliage(shape) || top(shapes, tops, x, y, z)) {
                return;
            }
            if (sunlight.at(x + offset[0], y + offset[1], z + offset[2], line) < line) {
                gone.add(pack(x, y, z));
                if (shape instanceof Shape.Plant plant && (plant.half() == PlantHalf.LOWER || plant.half() == PlantHalf.UPPER)) {
                    halves.add(new int[]{x, plant.half() == PlantHalf.LOWER ? y + 1 : y - 1, z});
                }
            }
        });
        for (int[] other : halves) {
            if (shapes.get(other[0], other[1], other[2]) instanceof Shape.Plant) {
                gone.add(pack(other[0], other[1], other[2]));
            }
        }
        return gone;
    }

    /**
     * Whether a leaf is the top of its tree's foliage in its column, or the lower half of a tall plant that is.
     *
     * @param shapes The tree's blocks.
     * @param tops   Highest foliage per column.
     */
    private static boolean top(ShapeGrid shapes, Map<Long, Integer> tops, int x, int y, int z) {
        int top = tops.get(pack(x, 0, z));
        return y == top || y == top - 1 && shapes.get(x, y, z) instanceof Shape.Plant plant
                && plant.half() == PlantHalf.LOWER;
    }

    /**
     * Removes leaves and plants that no longer touch wood through other leaves or plants, corners included, as shade
     * took what held them.
     *
     * @param shapes A tree's blocks; changed in place.
     */
    private static void dropHanging(ShapeGrid shapes) {
        Set<Long> held = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        shapes.forEachSorted((x, y, z, shape) -> {
            if (!foliage(shape)) {
                held.add(pack(x, y, z));
                queue.add(new int[]{x, y, z});
            }
        });
        while (!queue.isEmpty()) {
            int[] block = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = block[0] + dx;
                        int y = block[1] + dy;
                        int z = block[2] + dz;
                        Shape shape = shapes.get(x, y, z);
                        if (foliage(shape) && held.add(pack(x, y, z))) {
                            queue.add(new int[]{x, y, z});
                        }
                    }
                }
            }
        }
        shapes.removeIf((x, y, z) -> !held.contains(pack(x, y, z)));
    }

    /**
     * Whether a shape is foliage that shade can take: a leaf block or a plant, but not the moss that stands for a log.
     *
     * @param shape Shape to check.
     */
    static boolean foliage(Shape shape) {
        return shape instanceof Shape.Leaves || shape instanceof Shape.Foliage
                || shape instanceof Shape.Plant plant && plant.half() != PlantHalf.FULL;
    }

    /**
     * One number for a block position.
     */
    private static long pack(int x, int y, int z) {
        return ((long) (y + (1 << 20)) << 42) | ((long) (z + (1 << 20)) << 21) | (x + (1 << 20));
    }

    /**
     * For each column, the height below which the hills hide the sun: the highest the terrain rises above a ray climbing
     * toward the sun from the column.
     *
     * @param terrain The ground.
     * @param sun     Unit vector toward the sun.
     */
    static double[] horizon(Terrain terrain, Vector3d sun) {
        int size = terrain.size();
        double[] horizon = new double[size * size];
        Arrays.fill(horizon, Double.NEGATIVE_INFINITY);
        double flat = Math.hypot(sun.x(), sun.z());
        if (flat < 1e-6) {
            return horizon;
        }
        double stepX = sun.x() / flat;
        double stepZ = sun.z() / flat;
        double climb = sun.y() / flat;
        double highest = terrain.range()[1];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                double best = Double.NEGATIVE_INFINITY;
                for (int t = 1; ; t++) {
                    double px = x + 0.5 + t * stepX;
                    double pz = z + 0.5 + t * stepZ;
                    if (px < 0 || pz < 0 || px > size || pz > size || highest - t * climb <= best) {
                        break;
                    }
                    best = Math.max(best, terrain.heightAt(px, pz) - t * climb);
                }
                horizon[z * size + x] = best;
            }
        }
        return horizon;
    }

    /**
     * How light passes through each kind of block, as the share one block's width lets through.
     */
    enum Medium {
        /**
         * Air.
         */
        EMPTY(1),
        /**
         * A full leaf block, deep inside a crown; leaf blocks at a crown's edge are thinner.
         */
        LEAF(0.75),
        /**
         * Grass, ferns and other crossed plants.
         */
        PLANT(0.9),
        /**
         * Vines, buttons, saplings and other small decorations.
         */
        VINE(0.95),
        /**
         * Fences, walls, gates, slabs and stairs: thin wood with gaps.
         */
        WOOD(0.5),
        /**
         * Full logs and other solid cubes.
         */
        SOLID(0.05);

        /**
         * Share of the light one block's width lets through.
         */
        final double transmit;
        private final double density;

        /**
         * @param transmit Share of the light one block's width lets through.
         */
        Medium(double transmit) {
            this.transmit = transmit;
            density = -Math.log(transmit);
        }

        /**
         * The medium of a shape.
         *
         * @param shape A tree's shape.
         */
        static Medium of(Shape shape) {
            return switch (shape) {
                case Shape.Leaves leaves -> LEAF;
                case Shape.Plant plant -> plant.block().contains("vine") || plant.block().contains("lichen") ? VINE
                        : plant.half() != PlantHalf.FULL ? PLANT
                        : plant.block().contains("leaves") ? LEAF : SOLID;
                case Shape.FullBlock block -> SOLID;
                case Shape.Fence fence -> WOOD;
                case Shape.FenceGate gate -> WOOD;
                case Shape.Wall wall -> WOOD;
                case Shape.Slab slab -> WOOD;
                case Shape.Stair stair -> WOOD;
                default -> VINE;
            };
        }

        /**
         * Optical depth per block's width.
         */
        double density() {
            return density;
        }
    }

    /**
     * A grid's blocks laid out flat, for going through them over and over.
     */
    static final class Blocks {
        private final int[] min;
        private final int[] max;
        /**
         * The x, y and z of each block in turn.
         */
        private final int[] cells;
        /**
         * Each block's {@link Medium}, by its place in that list.
         */
        private final byte[] media;

        Blocks(ShapeGrid grid) {
            min = grid.min();
            max = grid.max();
            cells = new int[3 * grid.size()];
            media = new byte[grid.size()];
            int[] at = {0};
            grid.forEachSorted((x, y, z, shape) -> {
                int i = at[0]++;
                cells[3 * i] = x;
                cells[3 * i + 1] = y;
                cells[3 * i + 2] = z;
                media[i] = (byte) Medium.of(shape).ordinal();
            });
        }
    }

    /**
     * One direction light comes from and its share of all the light.
     */
    record Ray(Vector3d direction, double weight) {
    }

    /**
     * The light reaching any block of a scene, from the sun over its day's arc and from the sky.
     */
    static final class Sunlight {
        private final Volume volume;
        private final @Nullable Terrain terrain;
        private final Vector3d[] suns;
        /**
         * Each sun position's share of the sun's light, summing to {@link #DIRECT}.
         */
        private final double[] weights;
        private final double[][] horizons;

        /**
         * @param shapes    Every tree's blocks.
         * @param offsets   Each tree's move into the scene.
         * @param terrain   The ground.
         * @param heading   Sun heading at midday, in degrees: the middle of the arc.
         * @param elevation Sun elevation at midday, in degrees; the sun sinks toward the ends of the arc.
         */
        Sunlight(ShapeGrid[] shapes, int[][] offsets, @Nullable Terrain terrain, double heading, double elevation) {
            this(new Volume(Arrays.stream(shapes).map(Blocks::new).toArray(Blocks[]::new), offsets, -1,
                    Double.POSITIVE_INFINITY, terrain != null), terrain, heading, elevation);
        }

        /**
         * On level ground with no hills to shade, where a ray leaving the blocks given meets nothing more.
         *
         * @param lit   Which of the trees the light is asked for, at its blocks and right beside them.
         * @param reach The farthest sideways distance a ray counts, in blocks.
         */
        Sunlight(Blocks[] shapes, int[][] offsets, int lit, double heading, double elevation, double reach) {
            this(new Volume(shapes, offsets, lit, reach, false), null, heading, elevation);
        }

        private Sunlight(Volume volume, @Nullable Terrain terrain, double heading, double elevation) {
            this.volume = volume;
            this.terrain = terrain;
            double noon = Math.clamp(elevation, LOWEST_SUN, 90);
            suns = new Vector3d[DAY_ARC.length];
            weights = new double[DAY_ARC.length];
            horizons = new double[DAY_ARC.length][];
            double total = 0;
            for (int i = 0; i < DAY_ARC.length; i++) {
                double height = Math.max(LOWEST_SUN, noon * StrictMath.cos(StrictMath.toRadians(DAY_ARC[i])));
                suns[i] = direction(heading + DAY_ARC[i], height);
                // A low sun lights a level crown less, over the same width of sky.
                weights[i] = suns[i].y();
                total += weights[i];
            }
            for (int i = 0; i < suns.length; i++) {
                weights[i] *= DIRECT / total;
            }
            if (terrain != null) {
                IntStream.range(0, suns.length).parallel().forEach(i -> horizons[i] = horizon(terrain, suns[i]));
            }
        }

        /**
         * The light reaching a scene block, from 0 to 1, with every ray traced.
         */
        double at(int x, int y, int z) {
            // No light compares with NaN, so nothing stops early.
            return at(x, y, z, Double.NaN);
        }

        /**
         * The light reaching a scene block, from 0 to 1. Rays stop once the answer is sure either way against a line.
         *
         * @param line The light that matters; once the block surely has it, or surely cannot reach it, tracing stops.
         */
        double at(int x, int y, int z, double line) {
            int size = terrain == null ? 0 : terrain.size();
            int column = terrain == null ? 0 : Math.clamp(z, 0, size - 1) * size + Math.clamp(x, 0, size - 1);
            double light = 0;
            double left = 1;
            for (int i = 0; i < suns.length; i++) {
                left -= weights[i];
                if (terrain == null || y + 0.5 >= horizons[i][column]) {
                    light += weights[i] * volume.light(x, y, z, suns[i]);
                }
                if (light >= line || light + left < line) {
                    return light;
                }
            }
            double share = (1 - DIRECT) / SKY.length;
            for (Vector3d ray : SKY) {
                left -= share;
                light += share * volume.light(x, y, z, ray);
                if (light >= line || light + left < line) {
                    return light;
                }
            }
            return light;
        }
    }

    /**
     * Every tree's blocks in one dense box, as the optical density of each block, for fast rays.
     */
    private static final class Volume {
        private final int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        private final int[] size = new int[3];
        /**
         * Optical depth per block's width, in {@link #DENSITY_STEPS} steps per unit, unsigned.
         */
        private final byte[] density;
        /**
         * For each layer of the box, the optical depth an average column of the stand puts in a vertical ray from that
         * layer up, for rays that leave the box through a side.
         */
        private final double[] above;
        private final double reach;
        private final boolean continues;

        /**
         * @param shapes  Every tree's blocks.
         * @param offsets Each tree's move into the scene.
         * @param lit     The one tree light is asked for, which leaves out what no ray from it can reach; -1 for all.
         */
        Volume(Blocks[] shapes, int[][] offsets, int lit, double reach, boolean continues) {
            this.reach = reach;
            this.continues = continues;
            int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int i = 0; i < shapes.length; i++) {
                if (shapes[i].media.length == 0) {
                    continue;
                }
                for (int axis = 0; axis < 3; axis++) {
                    min[axis] = Math.min(min[axis], shapes[i].min[axis] + offsets[i][axis]);
                    max[axis] = Math.max(max[axis], shapes[i].max[axis] + offsets[i][axis]);
                }
            }
            if (lit >= 0) {
                // Light only comes from above. The blocks around the last one a ray enters decide how dense it is.
                int margin = (int) Math.ceil(reach) + 5;
                for (int axis = 0; axis < 3; axis++) {
                    min[axis] = Math.max(min[axis], shapes[lit].min[axis] + offsets[lit][axis] - (axis == 1 ? 3 : margin));
                    if (axis != 1) {
                        max[axis] = Math.min(max[axis], shapes[lit].max[axis] + offsets[lit][axis] + margin);
                    }
                }
            }
            for (int axis = 0; axis < 3; axis++) {
                size[axis] = max[axis] < min[axis] ? 0 : max[axis] - min[axis] + 1;
            }
            // Air is the first medium, so 0 is an empty block.
            byte[] media = new byte[size[0] * size[1] * size[2]];
            for (int i = 0; i < shapes.length; i++) {
                int[] cells = shapes[i].cells;
                for (int block = 0; block < shapes[i].media.length; block++) {
                    int index = index(cells[3 * block] + offsets[i][0], cells[3 * block + 1] + offsets[i][1],
                            cells[3 * block + 2] + offsets[i][2]);
                    if (index >= 0 && media[index] == 0) {
                        media[index] = shapes[i].media[block];
                    }
                }
            }
            density = new byte[media.length];
            Medium[] kinds = Medium.values();
            int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int z = 0; z < size[2]; z++) {
                for (int y = 0; y < size[1]; y++) {
                    for (int x = 0; x < size[0]; x++) {
                        int index = x + size[0] * (y + size[1] * z);
                        if (media[index] == 0) {
                            continue;
                        }
                        Medium medium = kinds[media[index]];
                        double value = medium.density();
                        if (medium == Medium.LEAF) {
                            // A leaf block at the crown's edge is thinner than one packed among others.
                            int packed = 0;
                            for (int[] side : sides) {
                                int other = index(x + min[0] + side[0], y + min[1] + side[1], z + min[2] + side[2]);
                                packed += other >= 0 && media[other] != 0 ? 1 : 0;
                            }
                            value *= EDGE_LEAF + (1 - EDGE_LEAF) * packed / sides.length;
                        }
                        density[index] = (byte) Math.min(255, Math.round(value * DENSITY_STEPS));
                    }
                }
            }
            above = new double[size[1] + 1];
            if (!continues) {
                return;
            }
            // How much each layer of the stand dims a vertical ray on average, over the columns that hold any of it, summed
            // from the top down.
            boolean[] stand = new boolean[size[0] * size[2]];
            for (int index = 0; index < density.length; index++) {
                if (media[index] != 0) {
                    stand[index % size[0] + size[0] * (index / (size[0] * size[1]))] = true;
                }
            }
            int columns = 0;
            for (boolean column : stand) {
                columns += column ? 1 : 0;
            }
            for (int y = size[1] - 1; y >= 0; y--) {
                double sum = 0;
                for (int z = 0; z < size[2]; z++) {
                    for (int x = 0; x < size[0]; x++) {
                        if (stand[x + size[0] * z]) {
                            sum += depth(x + size[0] * (y + size[1] * z));
                        }
                    }
                }
                above[y] = above[y + 1] + sum / Math.max(1, columns);
            }
        }

        /**
         * Optical depth per block's width at a box index.
         *
         * @param index Box index.
         */
        private double depth(int index) {
            return (density[index] & 0xFF) / DENSITY_STEPS;
        }

        /**
         * The box index of a scene block, or -1 outside the box.
         */
        private int index(int x, int y, int z) {
            int dx = x - min[0];
            int dy = y - min[1];
            int dz = z - min[2];
            if (dx < 0 || dy < 0 || dz < 0 || dx >= size[0] || dy >= size[1] || dz >= size[2]) {
                return -1;
            }
            return dx + size[0] * (dy + size[1] * dz);
        }

        /**
         * The share of light reaching a block along a ray: from the block's middle the ray walks block by block until it
         * leaves the box, and fades in each block by that block's density times the length it runs inside it. Leaving
         * through a side, it fades further as if the stand went on.
         *
         * @param ray Unit vector along the ray.
         */
        double light(int x, int y, int z, Vector3d ray) {
            double[] direction = {ray.x(), ray.y(), ray.z()};
            int[] cell = {x, y, z};
            int[] step = new int[3];
            double[] next = new double[3];
            double[] delta = new double[3];
            for (int axis = 0; axis < 3; axis++) {
                double d = direction[axis];
                step[axis] = d > 0 ? 1 : d < 0 ? -1 : 0;
                delta[axis] = d == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / d);
                next[axis] = d == 0 ? Double.POSITIVE_INFINITY : 0.5 * delta[axis];
            }
            double flat = Math.hypot(direction[0], direction[2]);
            double depth = 0;
            while (depth < OPAQUE) {
                int axis = next[0] < next[1] ? (next[0] < next[2] ? 0 : 2) : (next[1] < next[2] ? 1 : 2);
                double enter = next[axis];
                if (enter * flat > reach) {
                    break;
                }
                cell[axis] += step[axis];
                next[axis] += delta[axis];
                int index = index(cell[0], cell[1], cell[2]);
                if (index < 0) {
                    // Leaving through a side below the top, the ray would cross more of the forest the scene is a piece of: the
                    // rest of its way up fades as an average column of this stand would fade it.
                    int layer = cell[1] - min[1];
                    if (continues && layer >= 0 && layer < size[1] && direction[1] > 0) {
                        depth += above[layer] / direction[1];
                    }
                    break;
                }
                if (density[index] != 0) {
                    double exit = Math.min(next[0], Math.min(next[1], next[2]));
                    depth += depth(index) * (exit - enter);
                }
            }
            return Math.exp(-depth);
        }
    }
}
