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

import com.jeffch.arbor.preset.DecoratorSettings;
import com.jeffch.arbor.preset.WeightedBlocks;

import java.util.List;

/**
 * How some of a forest's trees are dead: how many, how they broke and what is left of them. Everything is a share from
 * 0 to 1 except the four weights.
 *
 * @param share            Share of the trees that are dead.
 * @param branchesOnGround Share of the broken-off branches that still lie around the tree.
 * @param growth           How much fungus and moss covers dead trees.
 * @param standing         Weight of trees that still stand, often without their top.
 * @param snapped          Weight of trees that left a stump, with the trunk on the ground.
 * @param uprooted         Weight of trees that fell whole, with their roots exposed.
 * @param stump            Weight of trees with only the stump left.
 * @param leaning          Share of the fallen trees caught by a standing one, where one is in reach.
 * @param highestBreak     The highest a snapped trunk breaks, as a share of its length.
 * @param trunkBreakage    How likely a fallen trunk breaks further.
 * @param branchBreakage   How likely each branch breaks.
 * @param leafy            Share of the dead trees that still have some leaves.
 * @param deadBushes       How much of the twigs carries dead bushes.
 */
public record DeadTreeSettings(double share, double branchesOnGround, double growth, int standing, int snapped,
                               int uprooted, int stump, double leaning, double highestBreak, double trunkBreakage,
                               double branchBreakage, double leafy, double deadBushes) {
    private static final WeightedBlocks SHELVES = WeightedBlocks.of("shelf_mushroom");
    private static final WeightedBlocks MUSHROOMS = new WeightedBlocks(List.of(
            new WeightedBlocks.Entry("brown_mushroom", 3), new WeightedBlocks.Entry("red_mushroom", 1)));
    public static final DeadTreeSettings DEFAULTS = new DeadTreeSettings(0.1, 0.4, 0.35, 30, 35, 20, 15, 0.15, 0.4, 0.3,
            0.6, 0.1, 0.25);

    /**
     * What grows on dead wood: moss and shelves on the logs, and small mushrooms on top of them.
     *
     * @param living The design's own, whose moss blocks are used.
     */
    public DecoratorSettings growths(DecoratorSettings living) {
        if (growth <= 0) {
            return living.withGrowths(living.moss().off(), living.fungus().off(), living.lichen().off());
        }
        return living.withGrowths(
                new DecoratorSettings.Moss(true, 0.9 * growth, 0.5, 3, 0.8, 0, 1, living.moss().blocks()),
                new DecoratorSettings.Growth(true, 0.8, 0.35 * growth, 0.5, 2, 0, 1, SHELVES),
                new DecoratorSettings.Growth(true, 0.8, 0.35 * growth, 0.5, 2, 0, 1, MUSHROOMS));
    }
}
