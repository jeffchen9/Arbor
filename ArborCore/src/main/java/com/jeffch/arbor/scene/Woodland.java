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

import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.shape.Shape;
import com.jeffch.arbor.shape.TreeBlocks;
import com.jeffch.arbor.shape.BushGrowth;
import com.jeffch.arbor.export.SchemWriter;
import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.DeadTree;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.Surroundings;
import com.jeffch.arbor.shape.BlockResolver;
import com.jeffch.arbor.shape.Direction;
import com.jeffch.arbor.shape.FenceConnections;
import com.jeffch.arbor.shape.PlantHalf;
import com.jeffch.arbor.shape.RootPlacer;
import com.jeffch.arbor.shape.ShapeGrid;
import com.jeffch.arbor.shape.SurvivalBlocks;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jspecify.annotations.Nullable;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A painted forest, grown one area at a time. An area gets every tree whose trunk stands in it, whole, so areas grown
 * apart hand over the same trees, each one once.
 */
public final class Woodland {
    /**
     * A {@link Ground} height where no tree can stand.
     */
    public static final int NONE = Integer.MIN_VALUE;
    /**
     * Trees per 1000 blocks of fully painted ground when none is asked for.
     */
    public static final double DEFAULT_DENSITY = 40;
    /**
     * Bushes per 1000 blocks of fully painted ground when none is asked for.
     */
    public static final double DEFAULT_BUSH_DENSITY = 40;
    /**
     * Half the width in degrees of the fade from level ground to a full lean.
     */
    static final double FADE = 5;
    /**
     * The furthest a trunk's foot is carried down; past it the drop is a cliff, and the foot stays over the edge.
     */
    private static final int DEEPEST_FOOT = 6;
    /**
     * The furthest a fallen tree may reach, which a tree waiting for the next region must fit in.
     */
    private static final int LONGEST_LOG = 480;
    /**
     * The tallest rock or wall a log comes to rest on, in blocks.
     */
    public static final int HIGHEST_REST = 3;
    private static final String DEAD_LEAVES = "minecraft:badlands";
    private static final int SAMPLES = 3;
    private static final int BATCH = 32;
    /**
     * How far sideways a shadow counts, in blocks.
     */
    private static final int SHADOW = 32;
    /**
     * The light a leaf needs at full shade. Higher than the preview's 0.25, so a whole forest of full-size trees thins
     * out more.
     */
    private static final double TOLERANCE = 0.35;
    /**
     * Where a tree stands in the small world its crown shyness is worked out in, far from its edges.
     */
    private static final int LOCAL = 1000;
    /**
     * How close two trees of one size may stand, as a share of the crown radius. It caps how dense the forest can get.
     */
    private static final double SPACING = 0.7;
    private final Climate climate;
    private final double density;
    private final List<Design> designs;
    private final List<ForestPlanner.Species> species = new ArrayList<>();
    private final long seed;
    /**
     * How close a root may come to another tree's trunk.
     */
    private static final double TRUNK_CLEARANCE = 3;
    private final Ground ground;
    private final ForestPlanner.Paint paint;
    /**
     * How far from its trunk a tree may put blocks. Wider ones are trimmed the same way in every area, so no area has
     * to guess whether a distant tree reaches it.
     */
    private final int reach;
    /**
     * Whether any design grows moss, fungus or lichen, which need the shade of the trees around.
     */
    private final boolean growing;
    /**
     * Each design's average crown measured from the foot of its trunk: base, top, radius and how far leaves reach past
     * branches; and one grown tree standing in for it as a neighbour's shade, with its origin.
     */
    private final double[][] crowns;
    private final ForestShade.Blocks[] stand;
    private final int[][] standOrigins;
    /**
     * How some of the trees are dead, or null when none are.
     */
    private final @Nullable DeadTreeSettings dead;

    public Woodland(List<Design> designs, long seed, Climate climate, Ground ground, ForestPlanner.Paint paint) {
        this(designs, seed, climate, DEFAULT_DENSITY, ground, paint);
    }
    public Woodland(List<Design> designs, long seed, Climate climate, double density, Ground ground,
                    ForestPlanner.Paint paint) {
        this(designs, seed, climate, density, ground, paint, null);
    }

    /**
     * @param density Trees wanted per 1000 blocks of fully painted ground, split between the designs by their shares.
     *                Space can hold fewer; the mix is kept first.
     * @param dead    How some of them are dead, or null when none are.
     */
    public Woodland(List<Design> designs, long seed, Climate climate, double density, Ground ground,
                    ForestPlanner.Paint paint, @Nullable DeadTreeSettings dead) {
        this.dead = dead == null || dead.share() <= 0 ? null : dead;
        this.density = density;
        this.designs = List.copyOf(designs);
        growing = this.designs.stream().anyMatch(one -> one.preset().hasGrowths());
        this.seed = seed;
        this.climate = climate;
        this.ground = ground;
        // Unpainted where nothing can stand, so a tree over water never takes room from one on the shore.
        this.paint = (x, z) -> ground.heightAt(x, z) == NONE ? 0 : paint.at(x, z);
        double widest = 0;
        crowns = new double[this.designs.size()][];
        stand = new ForestShade.Blocks[this.designs.size()];
        standOrigins = new int[this.designs.size()][];
        GeneratedTree[][] samples = this.designs.parallelStream().map(Woodland::samples).toArray(GeneratedTree[][]::new);
        int design = 0;
        for (Design one : this.designs) {
            if (one.preset().tree().bush() != null) {
                // Bushes are ground cover, spread by growBushes rather than planted as trees.
                crowns[design++] = new double[]{0, 1, 1, 0};
                species.add(new ForestPlanner.Species(0, 1, 1, 1));
                continue;
            }
            double bottom = 0;
            double height = 0;
            double radius = 0;
            double leaves = 0;
            for (int i = 0; i < SAMPLES; i++) {
                GeneratedTree sample = samples[design][i];
                double[] crown = SceneGenerator.crown(sample);
                bottom += crown[0] / SAMPLES;
                height += crown[1] / SAMPLES;
                leaves += SceneGenerator.leafReach(sample) / SAMPLES;
                radius += crown[2] / SAMPLES;
                int[] origin = SchemWriter.origin(sample);
                if (i == 0) {
                    stand[design] = new ForestShade.Blocks(sample.shapes());
                    standOrigins[design] = origin;
                }
                int[] low = sample.shapes().isEmpty() ? origin : sample.shapes().min();
                int[] high = sample.shapes().isEmpty() ? origin : sample.shapes().max();
                for (int axis = 0; axis < 3; axis += 2) {
                    widest = Math.max(widest, Math.max(origin[axis] - low[axis], high[axis] - origin[axis]));
                }
            }
            crowns[design++] = new double[]{bottom, height, Math.max(1, radius), leaves};
            species.add(new ForestPlanner.Species(one.share(), Math.max(1, (int) Math.round(SPACING * radius)), height, Math.max(1, radius)));
        }
        reach = (int) Math.ceil(widest * 1.25) + 4;
    }

    /**
     * Trees a design's size is measured on; none for a bush.
     */
    private static GeneratedTree[] samples(Design design) {
        return design.preset().tree().bush() != null ? new GeneratedTree[0] : IntStream.range(0, SAMPLES).parallel()
                .mapToObj(i -> TreeGenerator.generate(design.preset().withoutGrowths(), i)).toArray(GeneratedTree[]::new);
    }

    private static long bucket(int x, int z) {
        return (long) Math.floorDiv(x, 64) << 32 | Math.floorDiv(z, 64) & 0xFFFFFFFFL;
    }

    /**
     * The other trees within a range of one, in an order that depends only on where they stand.
     */
    private static List<ForestPlanner.Spot> neighbours(ForestPlanner.Spot spot,
                                                       Map<Long, List<ForestPlanner.Spot>> buckets, int range) {
        List<ForestPlanner.Spot> near = new ArrayList<>();
        for (int x = Math.floorDiv(spot.x() - range, 64); x <= Math.floorDiv(spot.x() + range, 64); x++) {
            for (int z = Math.floorDiv(spot.z() - range, 64); z <= Math.floorDiv(spot.z() + range, 64); z++) {
                for (ForestPlanner.Spot other : buckets.getOrDefault((long) x << 32 | z & 0xFFFFFFFFL, List.of())) {
                    if (other != spot && Math.hypot(other.x() - spot.x(), other.z() - spot.z()) <= range) {
                        near.add(other);
                    }
                }
            }
        }
        near.sort(Comparator.comparingInt(ForestPlanner.Spot::x).thenComparingInt(ForestPlanner.Spot::z));
        return near;
    }

    /**
     * The plane for a slope of dhdx and dhdz. Ground is level for a trunk below {@value #FADE} degrees short of the
     * start, leans half its angle at the start, and leans all of it {@value #FADE} degrees past.
     */
    static GroundPlane tilted(double dhdx, double dhdz, double start) {
        double slope = Math.hypot(dhdx, dhdz);
        double angle = StrictMath.atan(slope);
        double t = Math.clamp((StrictMath.toDegrees(angle) - (start - FADE)) / (2 * FADE), 0, 1);
        double tilt = angle * t * t * (3 - 2 * t);
        if (tilt == 0) {
            return GroundPlane.FLAT;
        }
        double scale = StrictMath.tan(tilt) / slope;
        return new GroundPlane(new Vector3d(-dhdx * scale, 1, -dhdz * scale));
    }

    /**
     * Grows the trees reaching into an area and hands them over one at a time, always in the same order for any two
     * trees, so overlapping crowns come out alike from every area.
     *
     * @param area      Columns where trunks stand; x and width are x, y and height are z. A tree reaching out of the
     *                  area is still whole.
     * @param maxHeight First height that is out of the world; blocks from it up are trimmed.
     */
    public void grow(Rectangle area, int maxHeight, Consumer<Tree> trees) {
        grow(area, maxHeight, null, trees);
    }

    /**
     * As above, with each tree's leaves thinned by the blocks already in the world.
     *
     * @param world What stands in the world around the area, or null for nothing.
     */
    public void grow(Rectangle area, int maxHeight, @Nullable Obstacles world, Consumer<Tree> trees) {
        if (species.stream().allMatch(one -> one.share() == 0)) {
            return;
        }
        Rectangle trunks = new Rectangle(area);
        // A tree's neighbours, within what its shyness or the shadows on its leaves can reach.
        int range = climate.crownShyness() > 0 || climate.shade() > 0 || growing || dead != null ? SHADOW + 2 * reach : 0;
        Rectangle window = new Rectangle(trunks);
        int widest = dead == null ? range : Math.max(range, logReach());
        window.grow(widest, widest);
        Map<ForestPlanner.Spot, List<Node>> stems = new ConcurrentHashMap<>();
        ForestCalibration boost = new ForestCalibration(seed, species, paint, climate.shade(), density, window);
        List<ForestPlanner.Spot> all = ForestPlanner.plan(seed, window, species, paint, climate.shade(), boost);
        Map<Long, List<ForestPlanner.Spot>> buckets = new HashMap<>();
        for (ForestPlanner.Spot spot : all) {
            buckets.computeIfAbsent(bucket(spot.x(), spot.z()), k -> new ArrayList<>()).add(spot);
        }
        List<ForestPlanner.Spot> spots = all.stream().filter(spot -> trunks.contains(spot.x(), spot.z())).toList();
        // Grown a batch at a time, so a large area does not hold all its trees at once.
        for (int from = 0; from < spots.size(); from += BATCH) {
            spots.subList(from, Math.min(spots.size(), from + BATCH)).parallelStream()
                    .map(spot -> grow(spot, neighbours(spot, buckets, range), maxHeight, world,
                            isDead(spot) ? stems(spot, neighbours(spot, buckets, logReach()), stems) : List.of()))
                    .toList().stream().flatMap(List::stream)
                    .forEach(tree -> {
                        if (!tree.blocks().isEmpty()) {
                            trees.accept(tree);
                        }
                    });
        }
    }

    /**
     * Spreads the bush designs over the painted ground of an area. Colonies start on a loose grid, more of them where
     * paint is stronger and the ground suits them, and each grows outward over the real terrain; where two meet, the
     * one that got there first keeps the column. The result for a column does not depend on which area asked for it.
     *
     * @param area      Columns wanted.
     * @param maxHeight The world's height limit.
     * @param density   Bushes started per 1000 blocks of fully painted ground that suits them, split between the bush
     *                  designs by their shares.
     * @param columns   Receives each covered column as a small tree of its own, so its blocks stay together.
     */
    public void growBushes(Rectangle area, int maxHeight, double density, Consumer<Tree> columns) {
        List<Design> bushes = designs.stream().filter(one -> one.preset().tree().bush() != null && one.share() > 0)
                .map(one -> one.preset().shapes().survival() ? new Design(one.preset().inSurvival(), one.share()) : one)
                .toList();
        if (bushes.isEmpty()) {
            return;
        }
        int shares = bushes.stream().mapToInt(Design::share).sum();
        double spacing = Math.sqrt(1000 / density);
        int widest = bushes.stream().mapToInt(one -> BushGrowth.reach(one.preset().tree().bush())).max().orElseThrow();
        BushGrowth.Ground painted = new BushGround();
        // A fence connects to the next column and a leaf lives off a log up to six away, so columns outside count.
        Rectangle around = new Rectangle(area);
        around.grow(SurvivalBlocks.MAX_LEAF_DISTANCE, SurvivalBlocks.MAX_LEAF_DISTANCE);
        Map<Long, Claim> claims = new HashMap<>();
        List<Colony> colonies = new ArrayList<>();
        for (int gx = (int) Math.floor((around.x - widest) / spacing); gx <= (around.x + around.width + widest) / spacing; gx++) {
            for (int gz = (int) Math.floor((around.y - widest) / spacing); gz <= (around.y + around.height + widest) / spacing; gz++) {
                TreeRandom random = TreeRandom.forPath(seed, "bush/" + gx + "/" + gz);
                int x = (int) Math.floor((gx + random.nextDouble()) * spacing);
                int z = (int) Math.floor((gz + random.nextDouble()) * spacing);
                if (random.nextDouble() * 15 >= paint.at(x, z) * Math.min(1, 1.6 * painted.suits(x, z))) {
                    continue;
                }
                double pick = random.nextDouble() * shares;
                int index = 0;
                while (index < bushes.size() - 1 && pick >= bushes.get(index).share()) {
                    pick -= bushes.get(index++).share();
                }
                Design design = bushes.get(index);
                long key = Double.doubleToRawLongBits(random.nextDouble());
                Colony colony = new Colony(design.preset(), key, x, z,
                        BushGrowth.spread(design.preset().tree().bush(), key, x, z, painted));
                colonies.add(colony);
                for (BushGrowth.Cell cell : colony.cells()) {
                    if (around.contains(cell.x(), cell.z())) {
                        claims.merge(ShapeGrid.key(cell.x() - area.x, 0, cell.z() - area.y), new Claim(colony, cell.age()),
                                (held, next) -> next.age() < held.age() ? next : held);
                    }
                }
            }
        }
        // Where bushes crowd, some are left without a column.
        Set<Long> holding = claims.values().stream().map(claim -> claim.colony().seed()).collect(Collectors.toSet());
        colonies.removeIf(colony -> !holding.contains(colony.seed()));
        ShapeGrid merged = new ShapeGrid();
        Map<Long, BlockResolver.Cached> states = new HashMap<>();
        for (Colony colony : colonies) {
            BushGrowth.build(colony.preset(), colony.seed(), colony.cells(), colony.x(), colony.z(), painted)
                    .grid().forEachSorted((x, y, z, shape) -> {
                        int rx = x + colony.x() - area.x;
                        int rz = z + colony.z() - area.y;
                        Claim claim = claims.get(ShapeGrid.key(rx, 0, rz));
                        if (claim != null && claim.colony() == colony) {
                            merged.put(rx, y, rz, shape);
                        }
                    });
        }
        // Where colonies meet, a leaf may have lost what held it, and a fence's neighbor may be another colony's.
        BushGrowth.dropFloating(merged, (x, z) -> painted.heightAt(x + area.x, z + area.y));
        FenceConnections.reachNeighbors(merged);
        if (bushes.getFirst().preset().shapes().survival()) {
            // And a leaf's log may have gone to another colony.
            SurvivalBlocks.keepLastingLeaves(merged);
        }
        Map<Long, Tree> grown = new LinkedHashMap<>();
        merged.forEachSorted((x, y, z, shape) -> {
            Claim claim = claims.get(ShapeGrid.key(x, 0, z));
            if (!area.contains(x + area.x, z + area.y) || y >= maxHeight) {
                return;
            }
            SpeciesPreset preset = claim.colony().preset();
            String state = states.computeIfAbsent(claim.colony().seed(),
                    key -> new BlockResolver.Cached(TreeBlocks.pick(preset.blocks(), key))).at(shape, x, y, z);
            if (state == null) {
                return;
            }
            Tree column = grown.computeIfAbsent(ShapeGrid.key(x, 0, z), key -> new Tree(x + area.x,
                    ground.heightAt(x + area.x, z + area.y) + 1, z + area.y, new ArrayList<>(), preset.tree().biome()));
            column.blocks().add(new Block(0, y - column.base(), 0, state, true));
        });
        grown.values().forEach(columns);
    }

    private Tree shaded(Tree tree, @Nullable Obstacles world) {
        return world == null || climate.shade() <= 0 ? tree
                : WorldShade.apply(tree, world, climate, TOLERANCE, SHADOW);
    }

    /**
     * How tall the tallest design stands, in blocks over the foot of its trunk.
     */
    public int tallest() {
        return (int) Math.ceil(Arrays.stream(crowns).mapToDouble(crown -> crown[1]).max().orElse(0));
    }

    private boolean isDead(ForestPlanner.Spot spot) {
        return dead != null && !designs.get(spot.species()).preset().shapes().conquest() && TreeRandom.forPath(spot.seed(), "dead/share").chance(dead.share());
    }

    /**
     * How far from its spot a fallen tree may put blocks.
     */
    private int logReach() {
        return Math.min(LONGEST_LOG, reach + (int) Math.ceil(1.3 * tallest()) + 8);
    }

    /**
     * The trunks around a tree, in world coordinates.
     *
     * @param known Those worked out already, by spot; receives the rest.
     */
    private List<Felling.Stem> stems(ForestPlanner.Spot spot, List<ForestPlanner.Spot> near,
                                     Map<ForestPlanner.Spot, List<Node>> known) {
        return near.stream().filter(other -> ground.heightAt(other.x(), other.z()) != NONE)
                .map(other -> new Felling.Stem(known.computeIfAbsent(other, this::stem), !isDead(other))).toList();
    }

    private List<Node> stem(ForestPlanner.Spot spot) {
        GroundPlane plane = plane(spot);
        Skeleton trunks = trunks(spot, plane);
        int[] origin = SchemWriter.origin(trunks, plane);
        int base = ground.heightAt(spot.x(), spot.z()) + 1;
        return moved(trunks.branches().getFirst().nodes(),
                new Vector3d(spot.x() - origin[0], base - origin[1], spot.z() - origin[2]));
    }

    private static List<Node> moved(List<Node> nodes, Vector3d by) {
        return nodes.stream().map(node -> new Node(node.position().add(by), node.radius())).toList();
    }

    private GroundPlane plane(ForestPlanner.Spot spot) {
        return plane(spot.x(), spot.z(), Math.max(3, crowns[spot.species()][2] / 2));
    }

    private Skeleton trunks(ForestPlanner.Spot spot, GroundPlane plane) {
        return TreeGenerator.trunks(designs.get(spot.species()).preset(), spot.seed(),
                new Environment(climate.wind(), climate.sunPull(), plane));
    }

    /**
     * One spot's tree: a living one, or what stands and what lies of a dead one.
     *
     * @param stems For a dead tree, the trunks around it in world coordinates.
     */
    private List<Tree> grow(ForestPlanner.Spot spot, List<ForestPlanner.Spot> near, int maxHeight,
                            @Nullable Obstacles world, List<Felling.Stem> stems) {
        int base = ground.heightAt(spot.x(), spot.z()) + 1;
        Surroundings around = climate.crownShyness() > 0 ? surroundings(spot, near, base) : null;
        GroundPlane plane = plane(spot);
        SpeciesPreset preset = designs.get(spot.species()).preset();
        // The trunks alone show where the tree will stand, which places the real ground around it before it grows.
        int[] origin = SchemWriter.origin(trunks(spot, plane), plane);
        Surroundings.Terrain terrain = (x, z) -> {
            int height = ground.heightAt(spot.x() + x - origin[0], spot.z() + z - origin[2]);
            return height == NONE ? NONE : height + 1 - base + origin[1];
        };
        Environment environment = new Environment(climate.wind(), climate.sunPull(), plane,
                (around == null ? Surroundings.OPEN : around).on(terrain));
        int[] offset = {spot.x() - origin[0], base - origin[1], spot.z() - origin[2]};
        if (!isDead(spot)) {
            GeneratedTree tree = TreeGenerator.generate(preset.withoutGrowths(), spot.seed(), environment);
            return List.of(shaded(finished(tree, preset, spot, near, origin, offset, terrain, maxHeight, true, false),
                    world));
        }
        preset = preset.withDecorators(dead.growths(preset.decorators()));
        Vector3d back = new Vector3d(-offset[0], -offset[1], -offset[2]);
        DeadTree remains = TreeGenerator.dead(preset, spot.seed(), environment, dead, land(offset, world),
                climate.wind() == null ? null : climate.wind().vector(),
                stems.stream().map(stem -> new Felling.Stem(moved(stem.nodes(), back), stem.sound())).toList());
        Grown standing = finished(remains.standing(), preset, spot, near, origin, offset, terrain, maxHeight, false, false);
        Grown fallen = finished(remains.fallen(), preset, spot, near, origin, offset, terrain, maxHeight, false, true);
        List<Block> lying = new ArrayList<>(fallen.all());
        Set<Long> wood = lying.stream().map(block -> ShapeGrid.key(block.x(), block.y(), block.z())).collect(Collectors.toSet());
        for (int[] cell : remains.soil()) {
            if (!preset.shapes().survival() && base + cell[1] - origin[1] < maxHeight
                    && wood.add(ShapeGrid.key(cell[0] - origin[0], cell[1] - origin[1], cell[2] - origin[2]))) {
                lying.add(new Block(cell[0] - origin[0], cell[1] - origin[1], cell[2] - origin[2], Felling.SOIL));
            }
        }
        // Only leaves need a biome's color.
        String biome = remains.leafy() ? DEAD_LEAVES : null;
        return List.of(new Tree(spot.x(), base, spot.z(), standing.all(), biome),
                new Tree(spot.x(), base, spot.z(), lying, biome, true));
    }

    /**
     * What a fallen tree can rest on: the ground, with any low rock or wall on it. Anything taller is in the way.
     *
     * @param offset The tree's move into the world.
     */
    private Felling.Land land(int[] offset, @Nullable Obstacles world) {
        return (x, z) -> {
            int wx = (int) Math.floor(x) + offset[0];
            int wz = (int) Math.floor(z) + offset[2];
            int height = ground.heightAt(wx, wz);
            if (height == NONE) {
                return Double.NaN;
            }
            int top = height + 1;
            while (world != null && top <= height + 1 + HIGHEST_REST && world.at(wx, top, wz) == Obstacles.SOLID) {
                top++;
            }
            return top > height + 1 + HIGHEST_REST ? Double.NaN : top - offset[1];
        };
    }

    /**
     * A grown tree's blocks in the world, before other blocks shade it.
     *
     * @param offset The tree's move into the world.
     * @param living Whether its leaves live, so shade takes some.
     * @param fallen Whether it lies on the ground, without a foot or roots.
     */
    private Grown finished(GeneratedTree tree, SpeciesPreset preset, ForestPlanner.Spot spot,
                           List<ForestPlanner.Spot> near, int[] origin, int[] offset, Surroundings.Terrain terrain,
                           int maxHeight, boolean living, boolean fallen) {
        int base = offset[1] + origin[1];
        int reach = fallen ? logReach() : this.reach;
        Set<Long> clinging = Set.of();
        if (climate.shade() > 0 || preset.hasGrowths()) {
            List<ForestShade.Blocks> grids = new ArrayList<>();
            List<int[]> moves = new ArrayList<>();
            for (ForestPlanner.Spot other : near) {
                int height = ground.heightAt(other.x(), other.z());
                if (height != NONE && !isDead(other) && Math.hypot(other.x() - spot.x(), other.z() - spot.z()) <= SHADOW + 2 * this.reach) {
                    int[] at = standOrigins[other.species()];
                    grids.add(stand[other.species()]);
                    moves.add(new int[]{other.x() - at[0], height + 1 - at[1], other.z() - at[2]});
                }
            }
            if (climate.shade() > 0 && living) {
                // A planted tree always stays: the planner has already kept trees out of ground too dark for them, and the
            // top of every crown keeps its leaves, so what shade strips is never a whole tree.
                ForestShade.apply(tree, offset,
                    grids.toArray(ForestShade.Blocks[]::new), moves.toArray(int[][]::new), climate.sunHeading(),
                    climate.sunElevation(), climate.shade(), SHADOW, TOLERANCE);
            }
            if (preset.hasGrowths() && !tree.shapes().isEmpty()) {
                grids.add(new ForestShade.Blocks(tree.shapes()));
                moves.add(offset);
                clinging = ForestShade.grow(tree, preset, (x, y, z) -> y < terrain.openAt(x, z),
                        new ForestShade.Sunlight(grids.toArray(ForestShade.Blocks[]::new), moves.toArray(int[][]::new),
                                grids.size() - 1, climate.sunHeading(), climate.sunElevation(), SHADOW), offset);
            }
        }
        Set<Long> held = clinging;
        BlockResolver.Cached states = new BlockResolver.Cached(tree.blocks());
        List<Block> blocks = new ArrayList<>();
        List<Block> growths = new ArrayList<>();
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            int dx = x - origin[0];
            int dy = y - origin[1];
            int dz = z - origin[2];
            if (Math.abs(dx) > reach || Math.abs(dz) > reach || base + dy >= maxHeight
                    || tree.roots().cells().contains(ShapeGrid.key(x, y, z))) {
                return;
            }
            String state = states.at(shape, x, y, z);
            if (state != null) {
                (held.contains(ShapeGrid.key(x, y, z)) ? growths : blocks)
                        .add(new Block(dx, dy, dz, state, ForestShade.foliage(shape)));
            }
        });
        // A cactus already grew on the real ground, stem by stem; what hangs over it is an arm.
        if (!fallen && preset.tree().cactus() == null) {
            settle(blocks, tree, origin, spot, base, states);
            addRoots(blocks, tree, origin, spot, base, near, states, maxHeight);
        }
        return new Grown(new Tree(spot.x(), base, spot.z(), blocks, preset.tree().biome()), growths);
    }

    private Tree shaded(Grown grown, @Nullable Obstacles world) {
        Tree shaded = shaded(grown.tree(), world);
        return grown.growths().isEmpty() ? shaded : shaded.withBlocks(new Grown(shaded, grown.growths()).all());
    }

    /**
     * A tree, and apart from it the moss, fungus and lichen that cling to it.
     */
    private record Grown(Tree tree, List<Block> growths) {
        List<Block> all() {
            if (growths.isEmpty()) {
                return tree.blocks();
            }
            // Shade takes leaves, never what lives off it; a root laid on the real ground goes first.
            Set<Long> taken = tree.blocks().stream().map(block -> ShapeGrid.key(block.x(), block.y(), block.z()))
                    .collect(Collectors.toSet());
            List<Block> all = new ArrayList<>(tree.blocks());
            growths.stream().filter(block -> !taken.contains(ShapeGrid.key(block.x(), block.y(), block.z())))
                    .forEach(all::add);
            return all;
        }
    }

    /**
     * Carries the foot of the trunk down to the real ground. The tree grew on a plane, so on rough or gently sloping
     * ground the downhill side of a wide foot would hang in the air.
     */
    private void settle(List<Block> blocks, GeneratedTree tree, int[] origin, ForestPlanner.Spot spot, int base,
                        BlockResolver.Cached states) {
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            boolean wood = shape instanceof Shape.FullBlock || shape instanceof Shape.Wall
                    || shape instanceof Shape.Stair || shape instanceof Shape.Slab
                    || shape instanceof Shape.Piece piece && piece.piece().upright()
                    || shape instanceof Shape.Plant plant && plant.half() == PlantHalf.FULL;
            int dx = x - origin[0];
            int dz = z - origin[2];
            if (!wood || Math.max(Math.abs(dx), Math.abs(dz)) > reach
                    || y > Math.floor(tree.ground().heightAt(x + 0.5, z + 0.5) + 1e-9)
                    || tree.shapes().get(x, y - 1, z) != null || tree.roots().cells().contains(ShapeGrid.key(x, y, z))) {
                return;
            }
            int foot = y - origin[1];
            int surface = ground.heightAt(spot.x() + dx, spot.z() + dz);
            String state = states.at(shape instanceof Shape.Piece ? shape : RootPlacer.SHAPE, x, y, z);
            if (surface == NONE || state == null || base + foot - surface - 1 > DEEPEST_FOOT) {
                return;
            }
            for (int dy = surface + 1 - base; dy < foot; dy++) {
                blocks.add(new Block(dx, dy, dz, state));
            }
        });
    }

    /**
     * Adds a tree's roots, shaped to the real ground, to its blocks.
     */
    private void addRoots(List<Block> blocks, GeneratedTree tree, int[] origin, ForestPlanner.Spot spot, int base,
                          List<ForestPlanner.Spot> near, BlockResolver.Cached states, int maxHeight) {
        Set<Long> taken = new HashSet<>();
        for (Block block : blocks) {
            taken.add(ShapeGrid.key(block.x(), block.y(), block.z()));
        }
        for (List<RootPlacer.Column> path : tree.roots().paths()) {
            layRoot(path, tree.roots().depth(), blocks, taken, origin, spot, base, near, states, maxHeight);
        }
        smoothRoots(blocks, taken, tree, origin, spot, base, states, maxHeight);
    }

    /**
     * Lays one root column by column from the trunk. A step is filled so the root stays one piece; the root ends where
     * there is no ground or no room, or at a step of more than two blocks.
     */
    private void layRoot(List<RootPlacer.Column> path, int depth, List<Block> blocks, Set<Long> taken, int[] origin,
                         ForestPlanner.Spot spot, int base, List<ForestPlanner.Spot> near,
                         BlockResolver.Cached states, int maxHeight) {
        int previous = base - 1;
        for (RootPlacer.Column column : path) {
            int dx = column.x() - origin[0];
            int dz = column.z() - origin[2];
            int surface = ground.heightAt(spot.x() + dx, spot.z() + dz);
            String state = states.at(RootPlacer.SHAPE, column.x(), column.ground(), column.z());
            if (state == null || surface == NONE || Math.abs(surface - previous) > 2
                    || !roomForRoot(spot, dx, dz, near)) {
                return;
            }
            int low = surface + 1 - depth;
            int high = surface + column.height();
            if (previous > surface) {
                high = Math.max(high, previous + 1);
            } else if (previous < surface) {
                low = Math.min(low, previous + 1);
            }
            for (int y = low; y <= high && y < maxHeight; y++) {
                if (taken.add(ShapeGrid.key(dx, y - base, dz))) {
                    blocks.add(new Block(dx, y - base, dz, state, false, true));
                }
            }
            previous = surface;
        }
    }

    /**
     * Whether a root may stand at this offset from its trunk: within the tree's reach, and short of every other trunk,
     * which would otherwise find the root where it wants to stand.
     */
    private boolean roomForRoot(ForestPlanner.Spot spot, int dx, int dz, List<ForestPlanner.Spot> near) {
        return Math.abs(dx) <= reach && Math.abs(dz) <= reach && near.stream()
                .filter(other -> other.x() != spot.x() || other.z() != spot.z())
                .noneMatch(other -> Math.hypot(other.x() - spot.x() - dx, other.z() - spot.z() - dz)
                        <= TRUNK_CLEARANCE);
    }

    /**
     * Adds the roots' stairs and slabs where the roots were laid: the ground may have moved a root away from one.
     */
    private void smoothRoots(List<Block> blocks, Set<Long> taken, GeneratedTree tree, int[] origin,
                             ForestPlanner.Spot spot, int base, BlockResolver.Cached states, int maxHeight) {
        Set<Long> laid = blocks.stream().filter(Block::root)
                .map(block -> ShapeGrid.key(block.x(), block.y(), block.z())).collect(Collectors.toSet());
        for (RootPlacer.Trim trim : tree.roots().trims()) {
            int dx = trim.x() - origin[0];
            int dz = trim.z() - origin[2];
            int surface = ground.heightAt(spot.x() + dx, spot.z() + dz);
            int y = surface + 1 + trim.above();
            if (surface == NONE || y >= maxHeight) {
                continue;
            }
            // It rests on a laid root, or, at ground level, leans against one.
            int dy = y - base;
            boolean held = laid.contains(ShapeGrid.key(dx, dy - 1, dz)) || trim.above() == 0
                    && Arrays.stream(Direction.values())
                    .anyMatch(side -> laid.contains(ShapeGrid.key(dx + side.dx(), dy, dz + side.dz())));
            if (!held) {
                continue;
            }
            String state = states.at(tree.shapes().get(trim.x(), trim.y(), trim.z()), trim.x(), trim.y(), trim.z());
            if (state != null && taken.add(ShapeGrid.key(dx, dy, dz))) {
                blocks.add(new Block(dx, dy, dz, state, false, true));
            }
        }
    }

    /**
     * The ground plane that best fits the surface around a trunk. Ground that is only gently sloped, or stepped by
     * whole blocks, counts as level; only the slope beyond {@value #LEVEL} degrees tilts the plane.
     */
    private GroundPlane plane(int x, int z, double radius) {
        int r = (int) Math.max(4, Math.round(radius));
        int here = ground.heightAt(x, z);
        double dhdx = (heightOr(x + r, z, here) - heightOr(x - r, z, here)) / (2.0 * r);
        double dhdz = (heightOr(x, z + r, here) - heightOr(x, z - r, here)) / (2.0 * r);
        return tilted(dhdx, dhdz, climate.slopeStart());
    }

    private int heightOr(int x, int z, int fallback) {
        int height = ground.heightAt(x, z);
        return height == NONE ? fallback : height;
    }

    /**
     * Where a tree's crown may grow given the crowns of the trees beside it, from the same rules as the preview. Only
     * neighbours whose crowns reach the same heights count; the crown of a small tree below leaves a tall one alone.
     * Trunks are taken as straight.
     */
    private Surroundings surroundings(ForestPlanner.Spot spot, List<ForestPlanner.Spot> near, int base) {
        List<SceneGenerator.Plan> plans = new ArrayList<>();
        List<double[]> centres = new ArrayList<>();
        double[] own = crowns[spot.species()];
        plans.add(plan(spot, LOCAL, LOCAL, base - 1));
        centres.add(new double[]{LOCAL + 0.5, LOCAL + 0.5, LOCAL + 0.5, LOCAL + 0.5});
        for (ForestPlanner.Spot other : near) {
            int height = ground.heightAt(other.x(), other.z());
            double[] crown = crowns[other.species()];
            if (height == NONE || isDead(other) || height + crown[0] >= base - 1 + own[1] || base - 1 + own[0] >= height + crown[1]) {
                continue;
            }
            int x = LOCAL + other.x() - spot.x();
            int z = LOCAL + other.z() - spot.z();
            plans.add(plan(other, x, z, height));
            centres.add(new double[]{x + 0.5, z + 0.5, x + 0.5, z + 0.5});
        }
        if (plans.size() == 1) {
            return null;
        }
        SceneGenerator.Plan[] all = plans.toArray(SceneGenerator.Plan[]::new);
        double[][] middles = centres.toArray(double[][]::new);
        double[] edges = SceneGenerator.edges(all, middles, 0, 2 * LOCAL, middles[0][0], middles[0][1]);
        return SceneGenerator.territory(all, middles, 0, 2 * LOCAL, edges, Math.clamp(climate.crownShyness(), 0, 1));
    }

    private SceneGenerator.Plan plan(ForestPlanner.Spot spot, int x, int z, int foot) {
        double[] crown = crowns[spot.species()];
        return new SceneGenerator.Plan(spot.seed(), x, foot, z, crown[0], crown[1], crown[2], crown[3]);
    }

    /**
     * The height of the ground block in a column, or {@link #NONE}.
     */
    @FunctionalInterface
    public interface Ground {
        int heightAt(int x, int z);
    }

    /**
     * One design of the forest. Its share is taken against the shares of the others.
     */
    public record Design(SpeciesPreset preset, int share) {
    }

    /**
     * The painted ground as bushes see it. They gather in hollows and at the foot of cliffs, where soil and water
     * collect, thin out on ridges and steep slopes, and leave clearings between broad patches.
     */
    private final class BushGround implements BushGrowth.Ground {
        private static final int NEAR = 3;
        private static final int AROUND = 8;
        private static final double PATCH = 14;
        private final ValueNoise3 patches = new ValueNoise3(seed);
        private final Map<Long, Double> suits = new HashMap<>();

        @Override
        public int heightAt(int x, int z) {
            return paint.at(x, z) == 0 ? BushGrowth.NONE : ground.heightAt(x, z) + 1;
        }

        @Override
        public double suits(int x, int z) {
            return suits.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, key -> {
                int here = ground.heightAt(x, z);
                if (here == NONE) {
                    return 0.0;
                }
                double slope = Math.hypot(near(x + NEAR, z, here) - near(x - NEAR, z, here),
                        near(x, z + NEAR, here) - near(x, z - NEAR, here)) / (2 * NEAR);
                double hollow = 0;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        hollow += (near(x + dx * AROUND, z + dz * AROUND, here) - here) / 8.0;
                    }
                }
                double soil = 0.6 + 0.12 * Math.clamp(hollow, -4, 4)
                        + 2 * (patches.at(x / PATCH, 0, z / PATCH) - 0.5);
                return Math.clamp(soil, 0, 1) * Math.clamp(1.8 - slope, 0.3, 1);
            });
        }

        /**
         * A nearby height, or this column's own where there is water or no map, which say nothing about the slope.
         */
        private int near(int x, int z, int here) {
            int height = ground.heightAt(x, z);
            return height == NONE ? here : height;
        }
    }

    private record Claim(Colony colony, double age) {
    }

    private record Colony(SpeciesPreset preset, long seed, int x, int z, List<BushGrowth.Cell> cells) {
    }

    /**
     * A block, measured from the tree's trunk base: x and z across, y up. Foliage is leaves and plants, which shade can
     * take and other blocks can replace. Root is surface and buried root wood, which may replace the ground.
     */
    public record Block(int x, int y, int z, String state, boolean foliage, boolean root) {
        public Block(int x, int y, int z, String state) {
            this(x, y, z, state, false);
        }

        public Block(int x, int y, int z, String state, boolean foliage) {
            this(x, y, z, state, foliage, false);
        }
    }

    /**
     * One tree's blocks, whole. {@code base} is the height of its lowest trunk block. {@code biome} is what its crown is
     * set to, or null for no change. {@code fallen} is a dead tree's logs and branches on the ground, whose blocks may be
     * {@link Felling#SOIL}.
     */
    public record Tree(int x, int base, int z, List<Block> blocks, @Nullable String biome, boolean fallen) {
        public Tree(int x, int base, int z, List<Block> blocks, @Nullable String biome) {
            this(x, base, z, blocks, biome, false);
        }

        public Tree withBlocks(List<Block> blocks) {
            return new Tree(x, base, z, blocks, biome, fallen);
        }

        public Tree withoutBiome() {
            return new Tree(x, base, z, blocks, null, fallen);
        }

        public Tree(int x, int base, int z, List<Block> blocks) {
            this(x, base, z, blocks, null);
        }
    }

    /**
     * Wind, sun, crown shyness and shade over the forest.
     *
     * @param wind         Wind, or null for calm.
     * @param sunPull      Multiplier on each design's sun force.
     * @param sunHeading   Direction toward the sun seen from above, 0 toward +x and 90 toward +z.
     * @param sunElevation The sun's height above the horizon, in degrees.
     * @param crownShyness From 0 (crowns overlap freely) to 1 (they keep clear of each other).
     * @param shade        From 0 (no leaves fall) to 1 (leaves in too little light fall).
     * @param slopeStart   Steepness in degrees at which trunks start to lean with the ground; the lean fades in over
     *                     {@value #FADE} degrees either side of it.
     */
    public record Climate(Environment.Wind wind, double sunPull, double sunHeading, double sunElevation,
                          double crownShyness, double shade, double slopeStart) {
        public static final Climate CALM = new Climate(null, 1, 90, 60, 0, 0, 15);
    }
}
