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

import com.jeffch.arbor.preset.Environment;

/**
 * Everything that describes the small preview forest, apart from the species. Sun and wind angles are headings seen
 * from above as for {@link Environment.Wind}: 0 is +x, 90 is +z.
 *
 * @param seed         Seed of the terrain, the tree positions and every tree.
 * @param size         Width and depth of the scene in blocks.
 * @param slopeDegrees General slope of the whole terrain, from 0 to 80.
 * @param slopeHeading Direction the ground faces, which is downhill: at 0 it falls toward +x and rises toward -x.
 * @param roughness    Height in blocks of the rolling Perlin hills laid over the slope; 0 is a smooth plane.
 * @param treeDensity  Trees per 1000 blocks of ground, from 0 to {@link #MAX_DENSITY}.
 * @param wind         Wind over the whole scene, or null for calm.
 * @param sunPull      Multiplier on the pull of each design's sun force, as for {@link Environment}.
 * @param sunHeading   Direction toward the sun, seen from above.
 * @param sunElevation Angle of the sun above the horizon in degrees, from 5 to 90; it sets where shade falls.
 * @param crownShyness How hard neighbouring crowns keep clear of each other, from 0 (they overlap freely) to 1.
 * @param shade        How strongly shade thins trees, from 0 to 1.
 */
public record SceneSettings(long seed, int size, double slopeDegrees, double slopeHeading, double roughness,
                            double treeDensity, Environment.Wind wind, double sunPull, double sunHeading,
                            double sunElevation, double crownShyness, double shade) {
    /**
     * Largest tree density, trees per 1000 blocks.
     */
    public static final double MAX_DENSITY = 40;
    /**
     * Most trees a scene ever grows, whatever the density; the size of the scene and the density can ask for more.
     */
    public static final int MAX_TREES = 400;
    /**
     * The default scene size in blocks.
     */
    public static final int DEFAULT_SIZE = 128;

    /**
     * A calm, gently rolling scene with moderate density, shyness and shade.
     *
     * @param seed Seed of the scene.
     */
    public static SceneSettings defaults(long seed) {
        return new SceneSettings(seed, DEFAULT_SIZE, 0, 0, 4, 8, null, 1, 90, 60, 0.5, 0.5);
    }
}
