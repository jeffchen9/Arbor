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

import com.jeffch.arbor.math.Vector3d;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The surroundings a tree grows in, kept apart from the species: wind, how hard the sun pulls, and the ground. A preset
 * describes a tree on a calm day in open, flat ground; an environment bends that. {@link #NONE} changes nothing, so a
 * preset generates exactly as it was written.
 *
 * @param wind    Wind over the tree, or null to keep whatever the preset has.
 * @param sunPull Multiplier on the pull of the force named {@value #SUN}; 1 keeps the preset's own.
 * @param ground  Ground the tree stands on, or null to keep the preset's own.
 * @param around  What is around the tree in a forest, or null for a tree growing alone; see {@link Surroundings}.
 */
public record Environment(@Nullable Wind wind, double sunPull, @Nullable GroundPlane ground,
                          @Nullable Surroundings around) {
    /**
     * No change to the preset.
     */
    public static final Environment NONE = new Environment(null, 1, null, null);
    /**
     * The conventional name of the sun force, which levels respond to by name.
     */
    public static final String SUN = "sun";
    /**
     * The name given to the wind force when a preset has none.
     */
    public static final String WIND = "wind";
    private static final double GUST_SIZE = 12;
    private static final double DIRECTION_VARIANCE = 30;
    private static final double FLEXIBILITY = 1.5;

    /**
     * An environment for a tree growing alone: no neighbours, no shade.
     *
     * @param wind    Wind over the tree, or null to keep the preset's.
     * @param sunPull Multiplier on the sun force.
     * @param ground  Ground, or null to keep the preset's.
     */
    public Environment(@Nullable Wind wind, double sunPull, @Nullable GroundPlane ground) {
        this(wind, sunPull, ground, null);
    }

    /**
     * The preset as it grows in this environment. Every wind force takes this wind's heading, strength and gusts, keeping
     * the species' own flexibility; a preset with no wind force gets one. The sun force is scaled by the pull, and the
     * ground replaced. Each is skipped when the environment leaves it unset.
     *
     * @param preset Preset as written.
     */
    public SpeciesPreset applyTo(SpeciesPreset preset) {
        if (wind == null && sunPull == 1 && ground == null) {
            return preset;
        }
        List<ForceSettings> forces = new ArrayList<>(preset.forceList().size() + 1);
        boolean hasWind = false;
        for (ForceSettings force : preset.forceList()) {
            if (wind != null && force.type() == ForceSettings.Type.WIND) {
                hasWind = true;
                ForceSettings.Wind own = force.wind();
                forces.add(new ForceSettings(force.name(), force.type(), wind.vector(), force.position(), wind.strength(),
                        force.falloff(), new ForceSettings.Wind(own.directionVariance(), wind.gust(), own.gustSize(),
                        own.heightPower(), own.flexibility())));
            } else if (sunPull != 1 && force.name().equals(SUN)) {
                forces.add(new ForceSettings(force.name(), force.type(), force.vector(), force.position(),
                        force.strength() * sunPull, force.falloff(), force.wind()));
            } else {
                forces.add(force);
            }
        }
        if (wind != null && !hasWind) {
            forces.add(new ForceSettings(WIND, ForceSettings.Type.WIND, wind.vector(), new Vector3d(0, 0, 0), wind.strength(),
                    0, new ForceSettings.Wind(DIRECTION_VARIANCE, wind.gust(), GUST_SIZE, 1, FLEXIBILITY)));
        }
        TreeSettings tree = preset.tree();
        if (ground != null) {
            tree = new TreeSettings(tree.sizeScale(), tree.maxHeight(), tree.roll(), tree.trunkSpread(), tree.sizeVariance(),
                    ground, tree.slopeRecovery(), tree.biome(), tree.bush(), tree.cactus());
        }
        return new SpeciesPreset(preset.name(), tree, preset.shapeControl(), forces, preset.shapes(), preset.blocks(),
                preset.levels(), preset.leaves(), preset.plantLayers(), preset.survival(), preset.simple(),
                preset.decorators());
    }

    /**
     * Wind over the tree.
     *
     * @param degrees  Direction it blows toward, seen from above: 0 is +x, 90 is +z.
     * @param strength Bend added per block grown, as for any force; the presets' own winds are about 0.04.
     * @param gust     How much gusts raise and lower the wind through the tree, from 0 to 1.
     */
    public record Wind(double degrees, double strength, double gust) {
        /**
         * The direction it blows toward as a unit vector.
         */
        public Vector3d vector() {
            double radians = StrictMath.toRadians(degrees);
            return new Vector3d(StrictMath.cos(radians), 0, StrictMath.sin(radians));
        }
    }
}
