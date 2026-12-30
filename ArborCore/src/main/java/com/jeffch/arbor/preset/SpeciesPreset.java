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

package com.jeffch.arbor.preset;

import com.jeffch.arbor.math.TreeRandom;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A complete tree species, as loaded from a preset file.
 *
 * @param name         Species name.
 * @param tree         Whole-tree settings.
 * @param shapeControl Crown shape limits.
 * @param forceList    Named forces that bend branches.
 * @param shapes       Voxelizer settings.
 * @param blocks       Block choices for each role.
 * @param levels       Branch levels, with the root first and every parent before its children.
 * @param leaves       Leaf cluster generators.
 * @param plantLayers  Plant layers, in priority order.
 * @param survival     Survival mode's own voxelizer settings and blocks.
 * @param simple       Whole-tree adjustments from the Simple view.
 * @param decorators   Finishing touches added to the finished tree.
 */
public record SpeciesPreset(String name, TreeSettings tree, ShapeControl shapeControl, List<ForceSettings> forceList,
                            VoxelSettings shapes, BlockSettings blocks, List<LevelPreset> levels,
                            List<LeafGenerator> leaves, List<PlantLayer> plantLayers, SurvivalSettings survival,
                            SimpleSettings simple, DecoratorSettings decorators) {

    /**
     * This preset at the overall size rolled for one tree, so every generation step sees the same scale.
     */
    public SpeciesPreset forSeed(long seed) {
        double variance = tree.sizeVariance();
        if (variance <= 0) {
            return this;
        }
        double factor = 1 + TreeRandom.forPath(seed, "tree/sizeVariance").range(-variance, variance);
        TreeSettings sized = new TreeSettings(tree.sizeScale() * factor, tree.maxHeight(), tree.roll(), tree.trunkSpread(), 0, tree.ground(), tree.slopeRecovery(), tree.biome(), tree.bush(), tree.cactus());
        return new SpeciesPreset(name, sized, shapeControl, forceList, shapes, blocks, levels, leaves, plantLayers, survival, simple, decorators);
    }

    private static LevelPreset bareWood(LevelPreset level) {
        return new LevelPreset(level.name(), level.parent(), level.segmentLength(), level.generation(), level.length(),
                level.orientation(), level.shape(), level.noise(), level.jink(), level.path(), level.breakage(),
                level.prune(), level.forces(), level.radius(), FlareSettings.NONE, true);
    }

    /**
     * This preset without leaves or plants, for a dead tree. Every level is wood, and there are at least two, since the
     * splinters of a broken trunk are drawn as branches.
     *
     * @param deadBushes Share of the crowded twigs that carry a dead bush.
     * @param standing Whether it is for the part still standing, which keeps its flare and smoothing.
     */
    public SpeciesPreset dead(boolean standing, double deadBushes) {
        List<LevelPreset> bare = new ArrayList<>(levels.stream().map(SpeciesPreset::bareWood).toList());
        if (bare.size() == 1) {
            bare.add(bare.getFirst());
        }
        if (standing) {
            bare.set(0, levels.getFirst());
        }
        return new SpeciesPreset(name, tree, shapeControl, forceList, shapes.bare(standing, deadBushes), blocks, bare, List.of(),
                List.of(), survival, simple, decorators);
    }

    /**
     * This preset with a plain trunk base: no root flare and no surface roots on any level.
     */
    public SpeciesPreset withoutFlares() {
        List<LevelPreset> plain = levels.stream().map(level -> new LevelPreset(level.name(), level.parent(),
                level.segmentLength(), level.generation(), level.length(), level.orientation(), level.shape(),
                level.noise(), level.jink(), level.path(), level.breakage(), level.prune(), level.forces(),
                level.radius(), FlareSettings.NONE, level.wood())).toList();
        return new SpeciesPreset(name, tree, shapeControl, forceList, shapes, blocks, plain, leaves, plantLayers,
                survival, simple, decorators);
    }

    /**
     * Whether moss, fungus or lichen grows on this tree. Bushes, cacti, survival and Conquest Reforged trees have none.
     */
    public boolean hasGrowths() {
        return decorators.anyGrowth() && tree.bush() == null && tree.cactus() == null && !shapes.survival()
                && !shapes.conquest();
    }

    /**
     * What a Conquest Reforged tree still needs picked before it has blocks, as a message; empty when it is ready.
     */
    public Optional<String> unpicked() {
        if (!shapes.conquest() || !shapes.conquestWood().isEmpty() && !shapes.conquestLeaves().isEmpty()) {
            return Optional.empty();
        }
        String missing = !shapes.conquestWood().isEmpty() ? "leaves"
                : shapes.conquestLeaves().isEmpty() ? "wood and leaves" : "wood";
        return Optional.of("Pick the Conquest Reforged " + missing + " first.");
    }

    public SpeciesPreset withoutGrowths() {
        return withDecorators(decorators.withGrowths(decorators.moss().off(), decorators.fungus().off(),
                decorators.lichen().off()));
    }

    public SpeciesPreset withDecorators(DecoratorSettings decorators) {
        return new SpeciesPreset(name, tree, shapeControl, forceList, shapes, blocks, levels, leaves, plantLayers,
                survival, simple, decorators);
    }

    /**
     * A bush preset with its sprawl multiplied, for a layer that wants it more or less spread out than designed.
     *
     * @param factor Multiplier; 1 leaves it as designed.
     */
    public SpeciesPreset withSprawl(double factor) {
        BushSettings bush = Objects.requireNonNull(tree.bush(), "not a bush");
        TreeSettings spread = new TreeSettings(tree.sizeScale(), tree.maxHeight(), tree.roll(), tree.trunkSpread(),
                tree.sizeVariance(), tree.ground(), tree.slopeRecovery(), tree.biome(),
                bush.withSprawl(bush.sprawl() * factor), null);
        return new SpeciesPreset(name, spread, shapeControl, forceList, shapes, blocks, levels, leaves, plantLayers,
                survival, simple, decorators);
    }

    /**
     * This preset switched to survival mode, whatever mode it was saved in: generation then uses its Survival values. A
     * cactus has no survival mode and stays as it is, and so does a Conquest Reforged tree.
     */
    public SpeciesPreset asSurvival() {
        if (tree.cactus() != null || shapes.conquest()) {
            return this;
        }
        return new SpeciesPreset(name, tree, shapeControl, forceList, survival.shapes(), blocks, levels, leaves,
                plantLayers, survival, simple, decorators);
    }

    /**
     * This preset voxelized with survival mode's own settings and blocks, and its own branch density.
     */
    public SpeciesPreset inSurvival() {
        return new SpeciesPreset(name, tree, shapeControl, forceList, survival.shapes(), survival.blocks(),
                SimpleAdjuster.branchDensity(levels, survival.branchDensity()), leaves, plantLayers, survival, simple, decorators);
    }
}
