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

import org.jspecify.annotations.Nullable;

/**
 * Settings for the tree as a whole.
 *
 * @param sizeScale     Multiplier on every distance in the preset.
 * @param maxHeight     Height in blocks where branches are cut off.
 * @param roll          Rotation of the whole tree around the vertical axis, in degrees.
 * @param trunkSpread   Typical distance in blocks of each trunk from the center when a tree has several.
 * @param sizeVariance  Largest random change to each tree's overall size, as a fraction; 0.15 means 85% to 115%.
 * @param ground        Plane the tree stands on, set in JSON by its normal vector; flat by default.
 * @param slopeRecovery Fraction of the trunk over which it turns from the ground normal back to upright.
 * @param biome         Name of the biome the tree's crown is set to when it is placed in a world, such as
 *                      {@code minecraft:swamp}; null leaves the world's biome as it is.
 * @param bush          Set when the design is a bush, which grows its own way; the other settings are then unused.
 * @param cactus        Set when the design is a cactus, in the same way.
 */
public record TreeSettings(double sizeScale, double maxHeight, Param roll, double trunkSpread,
                           double sizeVariance, GroundPlane ground, double slopeRecovery, @Nullable String biome,
                           @Nullable BushSettings bush, @Nullable CactusSettings cactus) {
    public enum Kind {
        TREE("Tree"), BUSH("Bush"), CACTUS("Cactus");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public Kind kind() {
        return bush != null ? Kind.BUSH : cactus != null ? Kind.CACTUS : Kind.TREE;
    }
}
