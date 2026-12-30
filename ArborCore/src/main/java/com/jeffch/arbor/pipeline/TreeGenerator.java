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

package com.jeffch.arbor.pipeline;

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.foliage.DensityGenerator;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.*;
import com.jeffch.arbor.scene.DeadTreeSettings;
import com.jeffch.arbor.scene.Felling;
import com.jeffch.arbor.scene.ForestShade;
import com.jeffch.arbor.shape.*;
import com.jeffch.arbor.skeleton.*;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Runs the full generation pipeline for one preset and seed.
 */
public final class TreeGenerator {
    /**
     * How wide the patches of leaves left on a dead tree are, in blocks.
     */
    private static final double LEAF_PATCH = 2.5;
    private static final List<String> BIOME_COLORED = List.of("oak_leaves", "dark_oak_leaves", "jungle_leaves",
            "acacia_leaves", "mangrove_leaves");

    private TreeGenerator() {
    }

    /**
     * Generates one tree. The steps run in a fixed order: Simple sliders and size variety adjust the preset, the
     * skeleton grows, leaf density is built, block types are rolled, wood and leaves become shapes, plants or survival
     * fixes are added, the ground clips what it buries, loose pieces are removed, walls settle, block rules are
     * measured, and decorators run last. The same preset and seed always give the same tree.
     *
     * @param species Preset to generate.
     */
    public static GeneratedTree generate(SpeciesPreset species, long seed) {
        return generate(species, seed, Environment.NONE);
    }

    /**
     * Generates one tree in an environment: the same steps as {@link #generate(SpeciesPreset, long)}, on the preset as that
     * environment bends it. A tree in a forest ({@link Environment#around()} set) grows its branches away from its
     * neighbours' crowns and stops them short of them, loses shaded twigs before its leaves grow, and its leaves thin
     * out in shade.
     *
     * @param species     Preset to generate.
     * @param environment Wind, sun and ground around the tree.
     */
    public static GeneratedTree generate(SpeciesPreset species, long seed, Environment environment) {
        species = environment.applyTo(species);
        long start = System.nanoTime();
        SpeciesPreset preset = effective(species, seed);
        BushSettings bush = preset.tree().bush();
        if (bush != null) {
            return bush(preset, bush, seed, start);
        }
        if (preset.tree().cactus() != null) {
            return cactus(preset, seed, start, environment.around());
        }
        boolean survival = preset.shapes().survival();
        GenerationBudget budget = new GenerationBudget();
        Surroundings around = environment.around();
        Skeleton skeleton = SkeletonGenerator.generate(preset, seed, budget, around);
        if (around != null) {
            skeleton = Crowding.dieBack(skeleton, around);
        }
        skeleton = placed(skeleton);
        DensityField density = DensityGenerator.generate(skeleton, preset, seed, budget);
        if (around != null) {
            density = Crowding.thin(density, skeleton, around);
        }
        TreeBlocks blocks = TreeBlocks.pick(preset.blocks(), seed);
        ShapeAvailability availability = survival ? ShapeAvailability.survival() : ShapeAvailability.of(blocks);
        ShapeGrid shapes = new ShapeGrid();
        PlantLayerPlacer.Placed plants = new PlantLayerPlacer.Placed(List.of(), Map.of());
        RootPlacer.Roots roots = RootPlacer.Roots.NONE;
        if (preset.shapes().conquest()) {
            conquest(preset, seed, skeleton, density, shapes, budget, around);
        } else if (!skeleton.branches().isEmpty()) {
            WoodVoxelizer.apply(skeleton, preset, seed, shapes, budget, density, availability);
            LeafVoxelizer.apply(density, preset.shapes(), seed, shapes, budget, availability);
            if (survival) {
                SurvivalBlocks.addFoliageSpines(shapes, skeleton, preset);
            } else {
                plants = PlantLayerPlacer.apply(skeleton, preset, density, seed, shapes, budget);
            }
            // Nothing goes below the ground, flat or sloped, such as long hanging strands.
            Surroundings.Terrain terrain = around == null ? null : around.terrain();
            shapes.removeIf(terrain == null ? preset.tree().ground()::buries : (x, y, z) -> y < terrain.openAt(x, z));
            if (survival) {
                SurvivalBlocks.finish(shapes, skeleton);
            } else {
                // Nothing floats: whatever cannot reach a trunk through touching blocks, corners included, goes.
                DetachedBlocks.apply(shapes, skeleton);
            }
            WallResolver.apply(shapes);
            blocks = blocks.placed(shapes, skeleton, preset.levels().stream().map(LevelPreset::name).toList());
            // Last, so hanging decorations cannot change the height range the block rules were measured on.
            DecoratorSettings decorators = preset.decorators();
            if (!survival) {
                Decorators.apply(shapes, decorators, preset.tree().ground(), seed,
                        decorators.pinecones().enabled() && decorators.pinecones().minLevel() > 0
                                ? BranchLevels.of(shapes, skeleton) : Map.of());
            }
            // Last: roots reach below ground, where the trim above would take them.
            roots = RootPlacer.apply(skeleton, preset, seed, shapes, preset.tree().ground(), budget, availability);
        }
        GeneratedTree tree = new GeneratedTree(seed, skeleton, shapes, density, System.nanoTime() - start, blocks,
                plants.counts(shapes), preset.tree().ground(), roots);
        if (preset.hasGrowths() && !shapes.isEmpty()) {
            ForestShade.grow(tree, preset);
        }
        return tree;
    }

    /**
     * Conquest Reforged's wood and the leaves, without plants or decorations.
     */
    private static void conquest(SpeciesPreset preset, long seed, Skeleton skeleton, DensityField density, ShapeGrid shapes,
                                 GenerationBudget budget, @Nullable Surroundings around) {
        if (skeleton.branches().isEmpty()) {
            return;
        }
        VoxelSettings settings = preset.shapes();
        boolean leafy = !settings.conquestLeaves().equals(ConquestLeaves.NONE);
        ShapeAvailability availability = ShapeAvailability.conquest(leafy);
        // Only where the roots run; their wood is carved together with the trunk's.
        RootPlacer.Roots roots = RootPlacer.apply(skeleton, preset, seed, new ShapeGrid(), preset.tree().ground(), budget,
                availability);
        Surroundings.Terrain terrain = around == null ? null : around.terrain();
        ShapeGrid.VoxelTest buried = terrain == null ? preset.tree().ground()::buries : (x, y, z) -> y < terrain.openAt(x, z);
        ConquestVoxelizer.apply(skeleton, preset, seed, shapes, budget, density, availability, roots.paths(),
                ConquestWood.named(settings.conquestWood()).orElse(ConquestWood.UNSET), buried);
        if (leafy) {
            LeafVoxelizer.conquest(density, seed, shapes, budget,
                    ConquestLeaves.named(settings.conquestLeaves()).orElse(ConquestLeaves.UNSET), settings.conquestLeafAmount());
        }
        shapes.removeIf(buried);
        DetachedBlocks.apply(shapes, skeleton);
    }

    /**
     * A dead tree: what this seed's tree became after it died. Its wood is broken and laid out before it becomes blocks,
     * so logs, stairs and fences face the way they lie.
     *
     * @param environment Wind, sun and ground around the tree while it lived.
     * @param land        The ground and whatever solid stands on it.
     * @param neighbours  Trunks standing nearby, in this tree's frame.
     */
    public static DeadTree dead(SpeciesPreset species, long seed, Environment environment, DeadTreeSettings settings,
                                Felling.Land land, @Nullable Vector3d wind, List<Felling.Stem> neighbours) {
        long start = System.nanoTime();
        SpeciesPreset preset = effective(environment.applyTo(species), seed);
        Surroundings around = environment.around();
        Skeleton living = SkeletonGenerator.generate(preset, seed, new GenerationBudget(), around);
        if (around != null) {
            living = Crowding.dieBack(living, around);
        }
        living = placed(living);
        living = new Skeleton(living.treeHeight(), living.branches().stream()
                .filter(branch -> preset.levels().get(Math.min(branch.level(), preset.levels().size() - 1)).wood()).toList());
        Felling.Felled felled = Felling.fell(living, settings, preset.shapes(), seed, land, wind, neighbours);
        List<Branch> anchors = felled.pieces().stream().map(piece -> new Branch(0, piece.levelName(), piece.pathId(),
                null, 0, piece.nodes())).toList();
        boolean leafy = felled.kind() != Felling.Kind.STUMP && !preset.shapes().survival()
                && TreeRandom.forPath(seed, "dead/leaves").chance(settings.leafy());
        return new DeadTree(felled.kind(),
                remains(preset, settings, seed, felled, felled.standing(), felled.standing(), land, true, leafy, start),
                remains(preset, settings, seed, felled, felled.fallen(), new Skeleton(living.treeHeight(), anchors), land,
                        false, leafy, start), leafy, felled.soil());
    }

    /**
     * The blocks of one half of a dead tree: what stands, with its roots, or what lies.
     *
     * @param anchors What each separate piece hangs together by.
     */
    private static GeneratedTree remains(SpeciesPreset living, DeadTreeSettings settings, long seed,
                                         Felling.Felled felled, Skeleton skeleton, Skeleton anchors, Felling.Land land,
                                         boolean standing, boolean leafy, long start) {
        SpeciesPreset preset = living.dead(standing, living.shapes().survival() ? 0 : settings.deadBushes());
        GenerationBudget budget = new GenerationBudget();
        TreeBlocks blocks = TreeBlocks.pick(preset.blocks(), seed);
        boolean survival = preset.shapes().survival();
        ShapeAvailability availability = survival ? ShapeAvailability.survival() : ShapeAvailability.of(blocks);
        ShapeGrid shapes = new ShapeGrid();
        RootPlacer.Roots roots = RootPlacer.Roots.NONE;
        if (!skeleton.branches().isEmpty()) {
            WoodVoxelizer.apply(skeleton, preset, seed, shapes, budget, null, availability, true);
            if (leafy && availability.leaves()) {
                deadLeaves(skeleton, living, seed, shapes, budget, availability);
                blocks = tinted(blocks);
            }
            shapes.removeIf((x, y, z) -> y + 0.5 < land.top(x + 0.5, z + 0.5));
            if (survival) {
                SurvivalBlocks.finish(shapes, skeleton);
            }
            DetachedBlocks.apply(shapes, anchors);
            WallResolver.apply(shapes);
            if (!shapes.isEmpty()) {
                blocks = blocks.placedAsGrown(shapes, skeleton, preset.levels().stream().map(LevelPreset::name).toList(),
                        felled.grownAt(), (int) Math.ceil(skeleton.treeHeight()));
            }
            if (standing) {
                roots = RootPlacer.apply(skeleton, preset, seed, shapes, preset.tree().ground(), budget, availability);
            }
        }
        return new GeneratedTree(seed, skeleton, shapes, DensityField.empty(), System.nanoTime() - start, blocks, Map.of(),
                preset.tree().ground(), roots);
    }

    /**
     * What is left of the leaves: patches of the crown the broken branches would carry.
     */
    private static void deadLeaves(Skeleton skeleton, SpeciesPreset living, long seed, ShapeGrid shapes,
                                   GenerationBudget budget, ShapeAvailability availability) {
        // Splinters and torn roots never had any.
        Skeleton twigs = new Skeleton(skeleton.treeHeight(), skeleton.branches().stream()
                .filter(branch -> !branch.pathId().contains("/splinter.") && !branch.pathId().contains("/root.")).toList());
        ShapeGrid leaves = new ShapeGrid();
        LeafVoxelizer.apply(DensityGenerator.generate(twigs, living, seed, budget), living.shapes(), seed, leaves, budget,
                availability);
        ValueNoise3 patches = new ValueNoise3(seed);
        leaves.forEachSorted((x, y, z, leaf) -> {
            if (shapes.get(x, y, z) == null && patches.at(x / LEAF_PATCH, y / LEAF_PATCH, z / LEAF_PATCH) > 0.48) {
                shapes.put(x, y, z, leaf);
            }
        });
    }

    /**
     * Leaves that no biome colors give way to oak leaves, which turn brown in the badlands.
     */
    private static TreeBlocks tinted(TreeBlocks blocks) {
        String leaves = blocks.block(BlockRole.LEAVES);
        return leaves != null && BIOME_COLORED.stream().anyMatch(name -> leaves.replace("minecraft:", "").startsWith(name))
                ? blocks : blocks.withLeaves("oak_leaves");
    }

    /**
     * A bush on the preset's ground, grown from the origin column.
     */
    private static GeneratedTree bush(SpeciesPreset preset, BushSettings bush, long seed, long start) {
        GroundPlane ground = preset.tree().ground();
        BushGrowth.Ground surface = on(ground);
        BushGrowth.Built built = BushGrowth.build(preset, seed, BushGrowth.spread(bush, seed, 0, 0, surface), 0, 0,
                surface);
        ShapeGrid shapes = built.grid();
        int[] plants = new int[1];
        shapes.forEachSorted((x, y, z, shape) -> plants[0] += shape instanceof Shape.Plant ? 1 : 0);
        return new GeneratedTree(seed, built.skeleton(), shapes, built.density(), System.nanoTime() - start,
                TreeBlocks.pick(preset.blocks(), seed), Map.of("plants", plants[0]), ground, RootPlacer.Roots.NONE);
    }

    /**
     * A cactus grown from the origin column, on the real ground around it when that is known.
     */
    private static GeneratedTree cactus(SpeciesPreset preset, long seed, long start, @Nullable Surroundings around) {
        GroundPlane ground = preset.tree().ground();
        Surroundings.Terrain terrain = around == null ? null : around.terrain();
        CactusGrowth.Built built = CactusGrowth.build(preset, seed, terrain != null ? terrain::openAt : on(ground));
        ShapeGrid shapes = built.grid();
        int[] plants = new int[1];
        // Height bands count from the foot of the cactus, not from plants lower down a slope.
        ShapeGrid body = new ShapeGrid();
        shapes.forEachSorted((x, y, z, shape) -> {
            if (shape instanceof Shape.Plant) {
                plants[0]++;
            } else {
                body.put(x, y, z, shape);
            }
        });
        TreeBlocks blocks = TreeBlocks.pick(preset.blocks(), seed);
        if (!body.isEmpty()) {
            blocks = blocks.placed(body, built.skeleton(), preset.levels().stream().map(LevelPreset::name).toList());
        }
        CactusGrowth.joinThinBlocks(built, blocks);
        return new GeneratedTree(seed, built.skeleton(), shapes,
                DensityGenerator.generate(built.skeleton(), preset, seed, new GenerationBudget()),
                System.nanoTime() - start, blocks,
                Map.of("plants", plants[0]), ground, RootPlacer.Roots.NONE);
    }

    private static BushGrowth.Ground on(GroundPlane plane) {
        return (x, z) -> (int) Math.floor(plane.heightAt(x + 0.5, z + 0.5));
    }

    /**
     * Only the trunks of the tree {@link #generate(SpeciesPreset, long, Environment)} would grow, without the branches,
     * leaves or blocks: exactly as it grows them, except where real ground ({@link Surroundings#terrain()}) bends them.
     *
     * @param species     Preset to generate.
     * @param environment Wind, sun and ground around the tree; its surroundings are not used.
     */
    public static Skeleton trunks(SpeciesPreset species, long seed, Environment environment) {
        SpeciesPreset preset = effective(environment.applyTo(species), seed);
        if (preset.tree().cactus() != null) {
            return CactusGrowth.build(preset, seed, on(preset.tree().ground())).skeleton();
        }
        return placed(SkeletonGenerator.trunks(preset, seed));
    }

    /**
     * The skeleton where it stands on the block grid. It is grown around the middle of the origin block; a single trunk
     * whose thickness looks better as an even number of blocks, such as 2x2, is moved half a block in x and z, onto the
     * corner where four blocks meet.
     */
    private static Skeleton placed(Skeleton skeleton) {
        List<Branch> trunks = skeleton.branches().stream().filter(branch -> branch.level() == 0).toList();
        if (trunks.size() != 1 || !rounderOnCorner(breastHeightRadius(trunks.get(0)))) {
            return skeleton;
        }
        Vector3d shift = new Vector3d(-0.5, 0, -0.5);
        return new Skeleton(skeleton.treeHeight(), skeleton.branches().stream().map(branch -> new Branch(branch.level(),
                        branch.levelName(), branch.pathId(), branch.parentPathId(), branch.parentT(),
                        branch.nodes().stream().map(node -> new Node(node.position().add(shift), node.radius())).toList()))
                .toList());
    }

    private static double breastHeightRadius(Branch trunk) {
        for (Node node : trunk.nodes()) {
            if (node.position().y() >= 1.3) {
                return node.radius();
            }
        }
        return trunk.nodes().get(trunk.nodes().size() - 1).radius();
    }

    /**
     * Whether a round trunk of this radius is closer to its true cross-section standing on a corner than in the middle of
     * a block. A block is wood when its middle lies within the radius, so each placement fills a fixed number of blocks.
     */
    static boolean rounderOnCorner(double radius) {
        double area = Math.PI * radius * radius;
        int corner = columns(radius, 0);
        return corner > 0 && Math.abs(corner - area) < Math.abs(columns(radius, 0.5) - area);
    }

    private static int columns(double radius, double centre) {
        int reach = (int) Math.ceil(radius) + 1;
        int count = 0;
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                double dx = x + 0.5 - centre;
                double dz = z + 0.5 - centre;
                if (dx * dx + dz * dz <= radius * radius) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * The preset exactly as one seed's tree is grown from it: Simple sliders, this seed's size variety, and Survival's own
     * settings when the tree is in survival mode.
     *
     * @param species Preset as written.
     */
    public static SpeciesPreset effective(SpeciesPreset species, long seed) {
        SpeciesPreset sized = SimpleAdjuster.apply(species).forSeed(seed);
        return sized.shapes().survival() ? sized.inSurvival() : sized;
    }
}
