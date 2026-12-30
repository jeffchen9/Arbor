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

/**
 * What a tree in a forest has around it: how much sun reaches each point, and what its crown must keep clear of. All
 * positions are in the tree's own frame, the one its skeleton is grown in, with the trunk base at the origin and +y up.
 *
 * <p>Crown shyness can come from blocks already standing around the tree ({@link #neighbours}), such as other trees
 * in a world, whatever made them: branches bend away from those blocks and stop short of them, and leaves keep a
 * gap. It can also come from per-sector limits ({@link #crownLimit}), such as the edge of the ground the tree has
 * to itself, with growth ({@link #crownGrowth}) that lets it reach out to fill that ground. Both may be set.
 *
 * @param light       Sunlight reaching a point, or null for full light everywhere.
 * @param shade       How strongly shade thins the tree, from 0 (not at all) to 1 (full): leaves fade out and branches
 *                    die back where the light is low.
 * @param crownLimit  How far the crown may reach from the trunk at each height (so a leaning trunk carries it along),
 *                    in each of {@link #SECTORS}
 *                    compass sectors, in blocks, or null for no limit. Sector {@code i} is centred on heading
 *                    {@code i * 360 / SECTORS} degrees, seen from above as for the wind: 0 is +x, 90 is +z.
 * @param neighbours  Blocks already standing around the tree, or null for none.
 * @param shyness     How far branches and leaves keep from those blocks, from 0 (they grow into them freely) to 1.
 * @param crownGrowth How much longer branches grow toward each sector, as a multiplier of at least 1, to fill room
 *                    the crown has there; null to grow as in the open. Sectors as for {@code crownLimit}.
 * @param stemLimits  For a tree of several stems, limits as for {@code crownLimit} for each stem, measured from that
 *                    stem, in the order the stems grow; null to measure every branch against {@code crownLimit}.
 * @param terrain     The real ground, which branches grow along instead of into; null for the preset's own.
 */
public record Surroundings(@Nullable LightField light, double shade, double @Nullable [] crownLimit,
                           @Nullable Neighbours neighbours, double shyness, double @Nullable [] crownGrowth,
                           double @Nullable [][] stemLimits, @Nullable Terrain terrain) {
    /**
     * Nothing around the tree.
     */
    public static final Surroundings OPEN = new Surroundings(null, 0, null);
    /**
     * Number of compass sectors in {@link #crownLimit()}.
     */
    public static final int SECTORS = 16;
    /**
     * Gap in blocks kept from neighbouring blocks at full shyness.
     */
    public static final double MAX_GAP = 1.5;
    /**
     * The most a crown envelope stretches toward room of its own, as a share of its size.
     */
    public static final double ENVELOPE_FLEX = 0.2;

    /**
     * Surroundings without neighbouring blocks.
     *
     * @param light      Sunlight reaching a point, or null for full light.
     * @param shade      Shade strength, from 0 to 1.
     * @param crownLimit Per-sector reach, or null for no limit.
     */
    public Surroundings(LightField light, double shade, double[] crownLimit) {
        this(light, shade, crownLimit, null, 0, null, null, null);
    }

    /**
     * Surroundings without extra growth.
     *
     * @param light      Sunlight reaching a point, or null for full light.
     * @param shade      Shade strength, from 0 to 1.
     * @param crownLimit Per-sector reach, or null for no limit.
     * @param neighbours Blocks already standing around the tree, or null for none.
     * @param shyness    How far branches and leaves keep from those blocks, from 0 to 1.
     */
    public Surroundings(LightField light, double shade, double[] crownLimit, Neighbours neighbours, double shyness) {
        this(light, shade, crownLimit, neighbours, shyness, null, null, null);
    }

    /**
     * Surroundings whose limits hold for every stem alike.
     *
     * @param light       Sunlight reaching a point, or null for full light.
     * @param shade       Shade strength, from 0 to 1.
     * @param crownLimit  Per-sector reach, or null for no limit.
     * @param neighbours  Blocks already standing around the tree, or null for none.
     * @param shyness     How far branches and leaves keep from those blocks, from 0 to 1.
     * @param crownGrowth Per-sector growth, or null for none.
     */
    public Surroundings(LightField light, double shade, double[] crownLimit, Neighbours neighbours, double shyness,
                        double[] crownGrowth) {
        this(light, shade, crownLimit, neighbours, shyness, crownGrowth, null, null);
    }

    /**
     * The same surroundings on this ground.
     */
    public Surroundings on(Terrain ground) {
        return new Surroundings(light, shade, crownLimit, neighbours, shyness, crownGrowth, stemLimits, ground);
    }

    /**
     * A per-sector value at a heading, blending linearly between the two nearest sectors.
     *
     * @param values  One value per sector.
     * @param degrees Heading seen from above: 0 is +x, 90 is +z.
     */
    private static double sectorValue(double[] values, double degrees) {
        double position = degrees / (360.0 / SECTORS);
        position -= Math.floor(position / SECTORS) * SECTORS;
        int lower = Math.min(SECTORS - 1, (int) position);
        double fraction = position - lower;
        return values[lower] * (1 - fraction) + values[(lower + 1) % SECTORS] * fraction;
    }

    /**
     * Whether a stem has limits of its own, measured from that stem rather than from the middle of all of them.
     *
     * @param stem Index of the stem, in the order the stems grow.
     */
    public boolean ownLimits(int stem) {
        return stemLimits != null && stem >= 0 && stem < stemLimits.length;
    }

    /**
     * How far a stem's branches may reach toward a heading, measured from that stem: its own limits when it has them
     * ({@link #ownLimits}), otherwise {@link #reach(double)}.
     *
     * @param stem    Index of the stem, in the order the stems grow.
     * @param degrees Heading seen from above: 0 is +x, 90 is +z.
     */
    public double reach(int stem, double degrees) {
        return ownLimits(stem) ? sectorValue(stemLimits[stem], degrees) : reach(degrees);
    }

    /**
     * How much longer branches grow toward a heading, blending between the two nearest sectors; 1 without growth.
     *
     * @param degrees Heading seen from above: 0 is +x, 90 is +z.
     */
    public double growth(double degrees) {
        return crownGrowth == null ? 1 : sectorValue(crownGrowth, degrees);
    }

    /**
     * A point near the tree as its crown envelope should see it. Toward room of its own, where branches grow longer,
     * the point is drawn in toward the trunk, so the envelope stretches that way by up to {@value #ENVELOPE_FLEX} of
     * its size and a crowded tree can lean its crown to its open side. Without growth the point is unchanged.
     *
     * @param centred Point with the trunk at the middle of block (0, 0).
     */
    public Vector3d envelopeView(Vector3d centred) {
        if (crownGrowth == null) {
            return centred;
        }
        double x = centred.x() - 0.5;
        double z = centred.z() - 0.5;
        double stretch = 1 + Math.clamp(growth(StrictMath.toDegrees(StrictMath.atan2(z, x))) - 1, 0, ENVELOPE_FLEX);
        return stretch == 1 ? centred : new Vector3d(0.5 + x / stretch, centred.y(), 0.5 + z / stretch);
    }

    /**
     * Whether neighbouring blocks shape this tree: there are some and shyness is above 0.
     */
    public boolean shy() {
        return neighbours != null && shyness > 0;
    }

    /**
     * The gap in blocks that branches and leaves keep from neighbouring blocks: {@value #MAX_GAP} at full shyness.
     */
    public double gap() {
        return MAX_GAP * Math.clamp(shyness, 0, 1);
    }

    /**
     * Whether a point lies within the gap of the middle of a neighbouring block, or inside one.
     *
     * @param x Point x in the tree's frame.
     * @param y Point y.
     * @param z Point z.
     */
    public boolean near(double x, double y, double z) {
        double gap = gap();
        int reach = (int) Math.ceil(gap + 0.5);
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (neighbours.occupied(bx, by, bz)) {
            return true;
        }
        double limit = (gap + 0.5) * (gap + 0.5);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    double cx = bx + dx + 0.5 - x;
                    double cy = by + dy + 0.5 - y;
                    double cz = bz + dz + 0.5 - z;
                    if (cx * cx + cy * cy + cz * cz <= limit && neighbours.occupied(bx + dx, by + dy, bz + dz)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Sunlight at a point: the light field's value, or full light when there is none.
     *
     * @param point Point in the tree's frame.
     */
    public double lightAt(Vector3d point) {
        return light == null ? 1 : light.at(point);
    }

    /**
     * How far the crown may reach toward a heading, blending linearly between the two nearest sectors, or infinity when
     * there is no limit.
     *
     * @param degrees Heading seen from above: 0 is +x, 90 is +z.
     */
    public double reach(double degrees) {
        if (crownLimit == null) {
            return Double.POSITIVE_INFINITY;
        }
        return sectorValue(crownLimit, degrees);
    }

    /**
     * Blocks that stand around a tree before it grows.
     */
    @FunctionalInterface
    public interface Neighbours {
        /**
         * Whether a block is taken.
         *
         * @param x Block x in the tree's frame.
         * @param y Block y in the tree's frame.
         * @param z Block z in the tree's frame.
         */
        boolean occupied(int x, int y, int z);
    }

    /**
     * The real ground around a tree.
     */
    @FunctionalInterface
    public interface Terrain {
        /**
         * The height of the first open block over the ground in a column, in the tree's frame, or
         * {@link Integer#MIN_VALUE} where the ground is unknown.
         */
        int openAt(int x, int z);
    }

    /**
     * Sunlight at a point.
     */
    @FunctionalInterface
    public interface LightField {
        /**
         * Light reaching a point.
         *
         * @param point Point in the tree's frame.
         * @return 1 in full sun down to 0 in full shade.
         */
        double at(Vector3d point);
    }
}
