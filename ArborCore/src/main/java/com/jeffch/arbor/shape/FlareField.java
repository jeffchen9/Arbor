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
import com.jeffch.arbor.preset.FlareSettings;
import com.jeffch.arbor.preset.ParamResolver;
import com.jeffch.arbor.skeleton.Branch;

/**
 * Radius multiplier for root-like spread around the base of a branch.
 */
final class FlareField {
    private final FlareSettings settings;
    private final double height;
    private final double angle;
    private final double phaseA;
    private final double phaseB;

    /**
     * Rolls this branch's flare angle and the two noise phases that make the lobes uneven.
     *
     * @param branch    Branch the flares belong to.
     * @param settings  Root flare settings of the branch's level.
     * @param sizeScale The tree's size scale.
     * @param resolver  Resolves the flare angle for the branch.
     * @param seed      Tree seed.
     */
    FlareField(Branch branch, FlareSettings settings, double sizeScale, ParamResolver resolver, long seed) {
        this.settings = settings;
        height = settings.height() * sizeScale;
        String key = "levels." + branch.levelName() + ".flares.angle";
        angle = StrictMath.toRadians(resolver.bind(settings.angle(), key, branch.pathId()).at(0));
        TreeRandom random = TreeRandom.forPath(seed, branch.pathId() + "#flare");
        phaseA = random.range(0, 2 * Math.PI);
        phaseB = random.range(0, 2 * Math.PI);
    }

    /**
     * Direction of the first lobe, in radians.
     */
    double angle() {
        return angle;
    }

    /**
     * Whether a distance up the branch is still within the flared base.
     *
     * @param arc Distance up the branch.
     */
    private boolean active(double arc) {
        return settings.radius() > 0 && height > 0 && arc < height;
    }

    /**
     * The largest the flare can make the radius at this height, used to size the area to fill.
     *
     * @param arc Distance up the branch.
     */
    double maximumScale(double arc) {
        return active(arc) ? 1 + settings.radius() * (1 + settings.noise()) : 1;
    }

    /**
     * The radius multiplier at a height and compass direction: largest at the base and shrinking with height, highest
     * on each lobe, varied by noise.
     *
     * @param arc Distance up the branch.
     * @param dx  X offset from the branch's center.
     * @param dz  Z offset from the branch's center.
     */
    double scale(double arc, double dx, double dz) {
        if (!active(arc)) {
            return 1;
        }
        double lobe = 1;
        if (settings.lobes() > 0 || settings.noise() > 0) {
            double theta = StrictMath.atan2(dz, dx);
            if (settings.lobes() > 0) {
                double wave = StrictMath.cos(settings.lobes() * (theta - angle) / 2);
                lobe = wave * wave;
            }
            lobe *= 1 + settings.noise() * 0.5 * (StrictMath.sin(3 * theta + phaseA) + StrictMath.sin(5 * theta + phaseB));
        }
        return 1 + settings.radius() * StrictMath.pow(1 - arc / height, settings.pinch()) * Math.max(0, lobe);
    }
}
