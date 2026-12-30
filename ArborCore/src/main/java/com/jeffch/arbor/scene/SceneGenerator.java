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

import com.jeffch.arbor.export.SchemWriter;
import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.Surroundings;
import com.jeffch.arbor.shape.RootPlacer;
import com.jeffch.arbor.shape.Shape;
import com.jeffch.arbor.shape.ShapeGrid;
import com.jeffch.arbor.shape.TreeBlocks;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import com.jeffch.arbor.skeleton.TrunkAxis;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Grows a preview forest of one species on generated terrain. The planner places the trees and estimates each one's
 * crown from a reference tree. Each tree has the ground nearest its trunk to itself, with taller trees claiming more
 * (its territory); with crown shyness its branches grow out to fill that ground and bend away and stop just short of
 * its edge, so the crowns tile the canopy with thin channels between them. All trees then grow at once from the same
 * inputs, so the result does not depend on the order they finish in. Last, shade is worked out from the grown blocks
 * themselves: leaves the sun cannot reach through the canopy fall away.
 */
public final class SceneGenerator {
    /**
     * Steepness in degrees at which trunks start to lean with the ground, the plugin's default.
     */
    private static final int SLOPE_START = 15;
    /**
     * Blocks kept free of trees along each edge of the scene.
     */
    private static final int MARGIN = 6;
    /**
     * Minimum spacing between trunks as a share of the average spacing the density gives.
     */
    private static final double SPACING = 0.65;
    /**
     * Random positions tried per tree wanted before the planner gives up on reaching the density.
     */
    private static final int ATTEMPTS = 30;
    /**
     * Share of a crown's leaves, from the bottom, below its estimated crown base; and from the outside, beyond its radius.
     */
    private static final double CROWN_QUANTILE = 0.05;
    /**
     * How far half shy crowns reach past the edge of their territory, in blocks; it grows as shyness falls toward 0.
     */
    private static final double OVERLAP = 1.5;
    /**
     * The most a crown grows to fill its territory, as a multiple of its natural reach.
     */
    private static final double GROWTH_CAP = 1.6;
    /**
     * Step in blocks when walking out to the edge of a territory.
     */
    private static final double TERRITORY_STEP = 0.5;
    /**
     * Step in blocks when tracing branches to measure how far leaves reach past them.
     */
    private static final double LEAF_SAMPLE = 0.5;
    /**
     * The farthest leaf reach measured, in blocks.
     */
    private static final int MAX_LEAF_REACH = 6;
    /**
     * Share of leaf blocks within the measured leaf reach of a branch.
     */
    private static final double LEAF_QUANTILE = 0.95;

    private SceneGenerator() {
    }

    /**
     * Generates the scene. The same preset and settings always give the same scene. Trees grow in parallel, so
     * {@code progress} and {@code cancelled} are called from worker threads; progress never twice at once, with counts
     * in increasing order.
     *
     * @param species   Species to plant.
     * @param settings  Scene settings.
     * @param progress  Receives the number of trees finished so far.
     * @param cancelled Checked between trees; when it turns true the work stops.
     * @return The scene, or null when cancelled.
     */
    public static Scene generate(SpeciesPreset species, SceneSettings settings, IntConsumer progress,
                                 BooleanSupplier cancelled) {
        long start = System.nanoTime();
        // Moss, fungus and lichen depend on the shade of the whole stand, so they wait until it is grown.
        SpeciesPreset preset = species.withoutGrowths();
        Terrain terrain = new Terrain(settings);
        List<int[]> spots = plant(settings);
        int count = spots.size();
        if (count == 0) {
            GeneratedTree empty = new GeneratedTree(settings.seed(), new Skeleton(0, List.of()), new ShapeGrid(),
                    DensityField.empty(), 0, TreeBlocks.oakDefaults(), Map.of(), GroundPlane.FLAT, RootPlacer.Roots.NONE);
            return new Scene(settings, terrain, List.of(), empty, System.nanoTime() - start);
        }
        if (cancelled.getAsBoolean()) {
            return null;
        }
        Plan[] plans = estimate(preset, settings, terrain, spots);
        double shyness = Math.clamp(settings.crownShyness(), 0, 1);
        double[][] centres = shyness > 0 ? centres(preset, settings, terrain, plans) : null;
        GeneratedTree[] grown = new GeneratedTree[count];
        AtomicInteger finished = new AtomicInteger();
        AtomicBoolean stopped = new AtomicBoolean();
        IntStream.range(0, count).parallel().forEach(i -> {
            if (stopped.get() || cancelled.getAsBoolean()) {
                stopped.set(true);
                return;
            }
            Plan plan = plans[i];
            double[] edges = shyness > 0 ? edges(plans, centres, i, settings.size(), centres[i][0], centres[i][1]) : null;
            Surroundings around = shyness > 0 ? territory(plans, centres, i, settings.size(), edges, shyness) : null;
            grown[i] = TreeGenerator.generate(preset, plan.seed, environment(settings, terrain, plan, around));
            synchronized (finished) {
                progress.accept(finished.incrementAndGet());
            }
        });
        if (stopped.get() || cancelled.getAsBoolean()) {
            return null;
        }
        int[][] offsets = new int[count][];
        for (int i = 0; i < count; i++) {
            offsets[i] = offset(plans[i], grown[i]);
        }
        if (settings.shade() > 0) {
            ForestShade.apply(grown, offsets, terrain, settings.sunHeading(), settings.sunElevation(), settings.shade());
        }
        if (species.hasGrowths()) {
            ForestShade.Sunlight light = new ForestShade.Sunlight(Arrays.stream(grown).map(GeneratedTree::shapes)
                    .toArray(ShapeGrid[]::new), offsets, terrain, settings.sunHeading(), settings.sunElevation());
            IntStream.range(0, count).parallel().forEach(i ->
                    ForestShade.grow(grown[i], species, grown[i].ground()::buries, light, offsets[i]));
        }
        return merge(settings, terrain, plans, grown, offsets, start);
    }

    /**
     * Where each tree's crown will stand, in scene coordinates: {x, z} over its foot, moved by how far its trunks lean
     * at the middle of its crown, then {x, z} of each of its stems at that height. A tree with one trunk has one stem, at
     * the crown's centre; a clump of stems spreads its crown around all of them. Only the trunks are grown for this, in
     * parallel.
     *
     * @param preset   Species to plant.
     * @param settings Scene settings.
     * @param terrain  The ground.
     * @param plans    Every tree's plan.
     */
    private static double[][] centres(SpeciesPreset preset, SceneSettings settings, Terrain terrain, Plan[] plans) {
        double[][] centres = new double[plans.length][];
        IntStream.range(0, plans.length).parallel().forEach(i -> {
            Plan plan = plans[i];
            Skeleton trunks = TreeGenerator.trunks(preset, plan.seed, environment(settings, terrain, plan, null));
            List<Branch> stems = trunks.branches().stream().filter(branch -> branch.level() == 0).toList();
            double leanX = 0;
            double leanZ = 0;
            double height = (plan.bottom + plan.top) / 2;
            if (!trunks.branches().isEmpty()) {
                Vector3d middle = new Vector3d(0.5, height, 0.5);
                Vector3d centred = TrunkAxis.ofTrunks(trunks.branches()).recenter(middle);
                leanX = middle.x() - centred.x();
                leanZ = middle.z() - centred.z();
            }
            double x = plan.x + 0.5 + leanX;
            double z = plan.z + 0.5 + leanZ;
            if (stems.size() < 2) {
                centres[i] = new double[]{x, z, x, z};
                return;
            }
            double[] centre = new double[2 + 2 * stems.size()];
            centre[0] = x;
            centre[1] = z;
            for (int k = 0; k < stems.size(); k++) {
                Vector3d stem = atHeight(stems.get(k).nodes(), height);
                centre[2 + 2 * k] = plan.x + stem.x();
                centre[3 + 2 * k] = plan.z + stem.z();
            }
            centres[i] = centre;
        });
        return centres;
    }

    /**
     * Where a stem crosses a height; below or above it, its nearest end.
     *
     * @param nodes  The stem's nodes, in tree coordinates.
     * @param height Height above the foot.
     */
    private static Vector3d atHeight(List<Node> nodes, double height) {
        for (int i = 1; i < nodes.size(); i++) {
            Vector3d a = nodes.get(i - 1).position();
            Vector3d b = nodes.get(i).position();
            if ((a.y() <= height) == (b.y() > height) && a.y() != b.y()) {
                return a.lerp(b, (height - a.y()) / (b.y() - a.y()));
            }
        }
        Vector3d first = nodes.get(0).position();
        Vector3d last = nodes.get(nodes.size() - 1).position();
        return Math.abs(first.y() - height) < Math.abs(last.y() - height) ? first : last;
    }

    /**
     * The wind, sun and ground a tree grows in, with its surroundings.
     *
     * @param settings Scene settings.
     * @param terrain  The ground.
     * @param plan     The tree's plan.
     * @param around   Its surroundings, or null.
     */
    private static Environment environment(SceneSettings settings, Terrain terrain, Plan plan, @Nullable Surroundings around) {
        // A gentle slope leaves trunks upright, as when trees are placed in a world.
        Vector3d normal = terrain.planeAt(plan.x + 0.5, plan.z + 0.5, Math.max(3, plan.radius / 2)).normal();
        GroundPlane ground = Woodland.tilted(-normal.x() / normal.y(), -normal.z() / normal.y(), SLOPE_START);
        return new Environment(settings.wind(), settings.sunPull(), ground, around);
    }

    /**
     * Where a tree's territory ends toward each compass sector, measured from a point: its crown centre (where its
     * trunks stand at mid-crown, as crown limits are measured from the trunk), or one stem of a clump. Walking out, the
     * first point nearer to one of another tree's stems than to any of its own, distance divided by height so taller
     * trees claim more; a clump so claims the ground around each of its stems, not only around its middle. Crowns are
     * placed where their trunks lean them, so a leaning tree claims ground on its leaning side. The scene's border ends
     * every territory. Toward open ground, infinity.
     *
     * @param plans   Every tree's plan.
     * @param centres Where each tree's crown and stems stand, from {@link #centres}.
     * @param index   The tree.
     * @param size    Scene size; no crown claims ground past its edge.
     * @param fromX   Scene x of the point measured from.
     * @param fromZ   Scene z of the point measured from.
     */
    static double[] edges(Plan[] plans, double[][] centres, int index, int size, double fromX, double fromZ) {
        Plan own = plans[index];
        double[] centre = centres[index];
        double farthest = own.radius * GROWTH_CAP + 4;
        List<double[]> near = new ArrayList<>();
        for (int j = 0; j < plans.length; j++) {
            double[] other = centres[j];
            if (j != index && Math.hypot(other[0] - centre[0], other[1] - centre[1]) < 2 * farthest + plans[j].radius) {
                for (int s = 2; s < other.length; s += 2) {
                    near.add(new double[]{other[s], other[s + 1], Math.max(1, plans[j].top)});
                }
            }
        }
        double[] edges = new double[Surroundings.SECTORS];
        double ownTall = Math.max(1, own.top);
        for (int k = 0; k < Surroundings.SECTORS; k++) {
            double heading = StrictMath.toRadians(k * 360.0 / Surroundings.SECTORS);
            double cos = StrictMath.cos(heading);
            double sin = StrictMath.sin(heading);
            double edge = Double.POSITIVE_INFINITY;
            for (double t = TERRITORY_STEP; t <= farthest && edge == Double.POSITIVE_INFINITY; t += TERRITORY_STEP) {
                double px = fromX + t * cos;
                double pz = fromZ + t * sin;
                if (px < 0 || pz < 0 || px > size || pz > size) {
                    // The scene ends here; its ground is the last any crown may claim.
                    edge = t - TERRITORY_STEP / 2;
                    break;
                }
                double mine = Double.POSITIVE_INFINITY;
                for (int s = 2; s < centre.length; s += 2) {
                    mine = Math.min(mine, Math.hypot(px - centre[s], pz - centre[s + 1]) / ownTall);
                }
                for (double[] other : near) {
                    if (Math.hypot(px - other[0], pz - other[1]) / other[2] < mine) {
                        edge = t - TERRITORY_STEP / 2;
                        break;
                    }
                }
            }
            edges[k] = edge;
        }
        return edges;
    }

    /**
     * A tree's territory as crown limits and growth. Fully shy, the crown grows out to the edge of its territory, up to
     * {@value #GROWTH_CAP} times its natural reach, and stops just short of it, leaving a thin channel; less shy, it grows
     * less and may reach past the edge, until at 0 it grows as in the open. Toward open ground the crown grows naturally.
     * A clump of stems also gets limits for each stem, measured from that stem, as each stem's crown keeps to the ground
     * around it.
     *
     * @param plans   Every tree's plan.
     * @param centres Where each tree's crown and stems stand, from {@link #centres}.
     * @param index   The tree.
     * @param size    Scene size.
     * @param edges   Where its territory ends, by sector, measured from its crown centre, from {@link #edges}.
     * @param shyness Crown shyness, above 0.
     */
    static Surroundings territory(Plan[] plans, double[][] centres, int index, int size, double[] edges,
                                  double shyness) {
        Plan own = plans[index];
        double[] growth = new double[Surroundings.SECTORS];
        for (int k = 0; k < Surroundings.SECTORS; k++) {
            double edge = edges[k];
            growth[k] = edge == Double.POSITIVE_INFINITY ? 1
                    : 1 + shyness * (Math.clamp(edge / own.radius, 1, GROWTH_CAP) - 1);
        }
        double[] centre = centres[index];
        double[][] stemLimits = null;
        if (centre.length > 4) {
            stemLimits = new double[(centre.length - 2) / 2][];
            for (int s = 0; s < stemLimits.length; s++) {
                stemLimits[s] = limits(own, edges(plans, centres, index, size, centre[2 + 2 * s], centre[3 + 2 * s]), shyness);
            }
        }
        return new Surroundings(null, 0, limits(own, edges, shyness), null, 0, growth, stemLimits, null);
    }

    /**
     * Crown limits from where a territory ends: branches stop short of the edge by as far as leaves reach past them, so
     * the leaves end at the edge, and less shy crowns may reach a little past it. Toward open ground, far.
     *
     * @param own     The tree's plan.
     * @param edges   Where the territory ends, by sector.
     * @param shyness Crown shyness, above 0.
     */
    private static double[] limits(Plan own, double[] edges, double shyness) {
        double farthest = own.radius * GROWTH_CAP + 4;
        double[] limits = new double[Surroundings.SECTORS];
        for (int k = 0; k < Surroundings.SECTORS; k++) {
            double edge = edges[k];
            limits[k] = edge == Double.POSITIVE_INFINITY ? farthest
                    : Math.max(1, edge - own.leafReach + OVERLAP * (1 - shyness) / shyness);
        }
        return limits;
    }

    /**
     * How far a grown tree moves into the scene: its paste point onto its foot.
     *
     * @param plan The tree's plan.
     * @param tree The grown tree.
     */
    private static int[] offset(Plan plan, GeneratedTree tree) {
        int[] origin = SchemWriter.origin(tree);
        return new int[]{plan.x - origin[0], plan.foot - origin[1], plan.z - origin[2]};
    }

    /**
     * Where the trees stand: random columns over the scene's interior, each at least a minimum spacing from the others
     * (Poisson-disc style dart throwing), as many as the density asks for up to {@link SceneSettings#MAX_TREES}. It
     * depends only on the seed, the size and the density.
     *
     * @param settings Scene settings.
     * @return Each tree's column as {x, z}, in planting order.
     */
    static List<int[]> plant(SceneSettings settings) {
        int span = settings.size() - 2 * MARGIN;
        List<int[]> spots = new ArrayList<>();
        if (span <= 0 || settings.treeDensity() <= 0) {
            return spots;
        }
        double area = (double) span * span;
        int wanted = (int) Math.min(SceneSettings.MAX_TREES, Math.round(settings.treeDensity() * area / 1000));
        if (wanted == 0) {
            return spots;
        }
        double spacing = SPACING * Math.sqrt(area / wanted);
        double spacingSquared = spacing * spacing;
        TreeRandom random = TreeRandom.forPath(settings.seed(), "scene/plant");
        for (int attempt = 0; attempt < wanted * ATTEMPTS && spots.size() < wanted; attempt++) {
            int x = MARGIN + Math.min(span - 1, (int) (random.nextDouble() * span));
            int z = MARGIN + Math.min(span - 1, (int) (random.nextDouble() * span));
            boolean free = true;
            for (int[] spot : spots) {
                double dx = spot[0] - x;
                double dz = spot[1] - z;
                if (dx * dx + dz * dz < spacingSquared) {
                    free = false;
                    break;
                }
            }
            if (free) {
                spots.add(new int[]{x, z});
            }
        }
        return spots;
    }

    /**
     * Each tree's seed, foot and estimated crown. One reference tree is grown alone and measured; every tree's crown is
     * that one scaled by the ratio of its size to the reference's, using the same per-seed size rule the tree will grow
     * with.
     *
     * @param preset   Species to plant.
     * @param settings Scene settings.
     * @param terrain  The ground.
     * @param spots    Tree columns.
     */
    private static Plan[] estimate(SpeciesPreset preset, SceneSettings settings, Terrain terrain, List<int[]> spots) {
        long referenceSeed = seed(settings.seed(), "scene/reference");
        GeneratedTree reference = TreeGenerator.generate(preset, referenceSeed,
                new Environment(settings.wind(), settings.sunPull(), null));
        double[] crown = crown(reference);
        double leafReach = leafReach(reference);
        double referenceSize = TreeGenerator.effective(preset, referenceSeed).tree().sizeScale();
        Plan[] plans = new Plan[spots.size()];
        for (int i = 0; i < plans.length; i++) {
            int x = spots.get(i)[0];
            int z = spots.get(i)[1];
            long seed = seed(settings.seed(), "scene/tree." + i);
            double scale = referenceSize > 0 ? TreeGenerator.effective(preset, seed).tree().sizeScale() / referenceSize : 1;
            int foot = (int) Math.floor(terrain.heightAt(x + 0.5, z + 0.5));
            double radius = Math.max(1, crown[2] * scale);
            plans[i] = new Plan(seed, x, foot, z, crown[0] * scale, crown[1] * scale, radius, leafReach * scale);
        }
        return plans;
    }

    /**
     * A seed drawn from the scene seed for one purpose.
     *
     * @param seed Scene seed.
     * @param path Name of the purpose.
     */
    private static long seed(long seed, String path) {
        return (long) (TreeRandom.forPath(seed, path).nextDouble() * Long.MAX_VALUE);
    }

    /**
     * Whether a shape is foliage: a leaf block or a plant, as leaves are often drawn.
     *
     * @param shape Shape to check.
     */
    static boolean foliage(Shape shape) {
        return ForestShade.foliage(shape);
    }

    /**
     * A grown tree's crown measured from its paste point: {bottom, top, radius}. The bottom is near the lowest leaves
     * and the radius near the widest, ignoring a few stray blocks; a tree without leaves is measured on all its blocks.
     *
     * @param tree Grown tree.
     */
    static double[] crown(GeneratedTree tree) {
        int[] origin = SchemWriter.origin(tree);
        boolean[] leafy = {false};
        tree.shapes().forEachSorted((x, y, z, shape) -> leafy[0] |= foliage(shape));
        List<double[]> points = new ArrayList<>();
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            if (!leafy[0] || foliage(shape)) {
                points.add(new double[]{y - origin[1], Math.hypot(x - origin[0], z - origin[2])});
            }
        });
        if (points.isEmpty()) {
            return new double[]{0, 1, 1};
        }
        double[] heights = points.stream().mapToDouble(point -> point[0]).sorted().toArray();
        double[] reaches = points.stream().mapToDouble(point -> point[1]).sorted().toArray();
        double bottom = heights[(int) (CROWN_QUANTILE * (heights.length - 1))];
        double top = heights[heights.length - 1] + 1;
        double radius = reaches[(int) ((1 - CROWN_QUANTILE) * (reaches.length - 1))] + 0.5;
        return new double[]{bottom, top, radius};
    }

    /**
     * How far a tree's leaves reach past its branches: most leaf blocks lie within this distance of a branch.
     *
     * @param tree The tree.
     */
    static double leafReach(GeneratedTree tree) {
        Set<Long> wood = new HashSet<>();
        for (Branch branch : tree.skeleton().branches()) {
            List<Node> nodes = branch.nodes();
            for (int i = 0; branch.level() > 0 && i + 1 < nodes.size(); i++) {
                Vector3d from = nodes.get(i).position();
                Vector3d step = nodes.get(i + 1).position().sub(from);
                int samples = Math.max(1, (int) Math.ceil(step.length() / LEAF_SAMPLE));
                for (int s = 0; s <= samples; s++) {
                    Vector3d point = from.add(step.scale(s / (double) samples));
                    wood.add(cell((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())));
                }
            }
        }
        if (wood.isEmpty()) {
            return 0;
        }
        List<Integer> reaches = new ArrayList<>();
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            if (!foliage(shape)) {
                return;
            }
            for (int d = 0; d <= MAX_LEAF_REACH; d++) {
                if (nearWood(wood, x, y, z, d)) {
                    reaches.add(d);
                    return;
                }
            }
            reaches.add(MAX_LEAF_REACH);
        });
        if (reaches.isEmpty()) {
            return 0;
        }
        Collections.sort(reaches);
        return reaches.get((int) (LEAF_QUANTILE * (reaches.size() - 1)));
    }

    /**
     * Whether a branch passes through a block on the shell at distance {@code d} around a block.
     *
     * @param wood Blocks branches pass through.
     * @param d    Shell distance, in blocks along the largest axis.
     */
    private static boolean nearWood(Set<Long> wood, int x, int y, int z, int d) {
        for (int dx = -d; dx <= d; dx++) {
            for (int dy = -d; dy <= d; dy++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) == d
                            && wood.contains(cell(x + dx, y + dy, z + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * One number for a block position.
     */
    private static long cell(int x, int y, int z) {
        return ((long) (y + (1 << 20)) << 42) | ((long) (z + (1 << 20)) << 21) | (x + (1 << 20));
    }

    /**
     * Puts every grown tree into one: shapes, blocks and skeletons moved so each tree's paste point stands on its foot.
     * Where trees claim the same voxel the one planted first keeps it.
     *
     * @param settings Scene settings.
     * @param terrain  The ground.
     * @param plans    Every tree's plan.
     * @param grown    Every grown tree, in planting order.
     * @param offsets  Each tree's move into the scene, from {@link #offset}.
     * @param start    When generation started, from {@link System#nanoTime()}.
     */
    private static Scene merge(SceneSettings settings, Terrain terrain, Plan[] plans, GeneratedTree[] grown, int[][] offsets,
                               long start) {
        ShapeGrid shapes = new ShapeGrid();
        List<TreeBlocks.Part> parts = new ArrayList<>(grown.length);
        List<Branch> branches = new ArrayList<>();
        Map<String, Integer> plants = new LinkedHashMap<>();
        List<PlacedTree> trees = new ArrayList<>(grown.length);
        double treeHeight = 0;
        for (int i = 0; i < grown.length; i++) {
            GeneratedTree tree = grown[i];
            Plan plan = plans[i];
            int[] origin = SchemWriter.origin(tree);
            int dx = offsets[i][0];
            int dy = offsets[i][1];
            int dz = offsets[i][2];
            parts.add(new TreeBlocks.Part(tree.shapes(), tree.blocks(), dx, dy, dz));
            Vector3d offset = new Vector3d(dx, dy, dz);
            String tag = "t" + i + ":";
            for (Branch branch : tree.skeleton().branches()) {
                branches.add(new Branch(branch.level(), branch.levelName(), tag + branch.pathId(),
                        branch.parentPathId() == null ? null : tag + branch.parentPathId(), branch.parentT(),
                        branch.nodes().stream().map(node -> new Node(node.position().add(offset), node.radius())).toList()));
            }
            tree.plants().forEach((name, number) -> plants.merge(name, number, Integer::sum));
            treeHeight = Math.max(treeHeight, tree.skeleton().treeHeight());
            int top = tree.shapes().isEmpty() ? origin[1] : tree.shapes().max()[1];
            trees.add(new PlacedTree(plan.x, plan.foot, plan.z, plan.seed, top - origin[1] + 1, crown(tree)[2]));
        }
        TreeBlocks blocks = TreeBlocks.merge(shapes, parts);
        GeneratedTree forest = new GeneratedTree(settings.seed(), new Skeleton(treeHeight, List.copyOf(branches)), shapes,
                DensityField.empty(), System.nanoTime() - start, blocks, Map.copyOf(plants), GroundPlane.FLAT,
                RootPlacer.Roots.NONE);
        return new Scene(settings, terrain, List.copyOf(trees), forest, System.nanoTime() - start);
    }

    /**
     * One tree as planned before it grows.
     *
     * @param x         Column x of the trunk.
     * @param foot      Height of the block at the foot of the trunk: the terrain surface, rounded down.
     * @param z         Column z of the trunk.
     * @param bottom    Estimated crown base above the foot.
     * @param top       Estimated height above the foot.
     * @param radius    Estimated crown radius.
     * @param leafReach How far its leaves reach past its branches, in blocks.
     */
    record Plan(long seed, int x, int foot, int z, double bottom, double top, double radius, double leafReach) {
    }
}
