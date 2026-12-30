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

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.ParamResolver;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.GenerationLimitException;
import com.jeffch.arbor.skeleton.Node;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fills branches' full-block segments with logs, records which branch owns each log and, for the trunk, how far each
 * nearby voxel lies inside its surface.
 */
final class LogRasterizer {
    /**
     * Six-sided wood, where grains cross.
     */
    static final Shape.FullBlock JUNCTION = new Shape.FullBlock(GrainAxis.NONE);
    private static final double SURFACE_MARGIN = 1;
    /**
     * How steep a trunk segment is, as the share of its length that is vertical, to be filled as stacked discs.
     */
    private static final double STEEP = 0.35;
    /**
     * How far a disc layer reaches past a segment's ends, in blocks, so layers meet the next segment's.
     */
    private static final double HALF_LAYER = 0.5;

    private final WoodContext context;
    private final ShapeGrid grid;
    private final GenerationBudget budget;
    private final ParamResolver resolver;
    private final Map<Long, Integer> owners = new HashMap<>();
    private final Map<Long, Double> trunkClearance = new HashMap<>();

    /**
     * @param context The voxelization's shared state and rules.
     */
    LogRasterizer(WoodContext context) {
        this.context = context;
        grid = context.grid;
        budget = context.budget;
        resolver = new ParamResolver(context.seed);
    }

    /**
     * The log grain for a segment: whichever world axis it runs along most.
     *
     * @param direction Direction of the segment.
     */
    private static GrainAxis axisOf(Vector3d direction) {
        double x = Math.abs(direction.x());
        double y = Math.abs(direction.y());
        double z = Math.abs(direction.z());
        if (y >= x && y >= z) {
            return GrainAxis.Y;
        }
        return x >= z ? GrainAxis.X : GrainAxis.Z;
    }

    /**
     * Where a trunk crosses the ground, as {x, z}: its first node when it never does.
     *
     * @param nodes The trunk's nodes.
     */
    static double[] atGround(List<Node> nodes) {
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Vector3d a = nodes.get(i).position();
            Vector3d b = nodes.get(i + 1).position();
            if (a.y() <= 0 && b.y() > 0) {
                double t = (0 - a.y()) / (b.y() - a.y());
                return new double[]{a.x() + (b.x() - a.x()) * t, a.z() + (b.z() - a.z()) * t};
            }
        }
        return new double[]{nodes.get(0).position().x(), nodes.get(0).position().z()};
    }

    /**
     * Which branch, by its position in the skeleton, first placed each log, by packed position.
     */
    Map<Long, Integer> owners() {
        return owners;
    }

    /**
     * How far each voxel near the trunk lies inside its surface, by packed position; filled only when the trunk surface
     * is tracked.
     */
    Map<Long, Double> trunkClearance() {
        return trunkClearance;
    }

    /**
     * A thick branch that stops with nothing past its tip shows the log's rings there.
     *
     * @param branch Branch to check.
     */
    void markCutEnd(Branch branch) {
        List<Node> nodes = branch.nodes();
        if (nodes.size() < 2) {
            return;
        }
        double arc = 0;
        for (int i = 0; i + 2 < nodes.size(); i++) {
            arc += nodes.get(i + 1).position().sub(nodes.get(i).position()).length();
        }
        if (context.segmentClass(branch, nodes.size() - 2, arc) != ShapeClass.FULL) {
            return;
        }
        Vector3d tip = nodes.get(nodes.size() - 1).position();
        Vector3d direction = tip.sub(nodes.get(nodes.size() - 2).position());
        GrainAxis axis = axisOf(direction);
        int x = (int) Math.floor(tip.x());
        int y = (int) Math.floor(tip.y());
        int z = (int) Math.floor(tip.z());
        int nextX = x + (axis == GrainAxis.X ? (direction.x() > 0 ? 1 : -1) : 0);
        int nextY = y + (axis == GrainAxis.Y ? (direction.y() > 0 ? 1 : -1) : 0);
        int nextZ = z + (axis == GrainAxis.Z ? (direction.z() > 0 ? 1 : -1) : 0);
        if (grid.get(x, y, z) instanceof Shape.FullBlock full && full.axis() == axis && grid.get(nextX, nextY, nextZ) == null) {
            grid.put(x, y, z, new Shape.FullBlock(axis, true));
        }
    }

    /**
     * Fills every full-block segment of a branch: a line of blocks along the center, then the solid tapered cone around
     * it.
     *
     * @param branch      Branch to fill.
     * @param branchIndex Branch's position in the skeleton, recorded as each block's owner.
     */
    void rasterizeFull(Branch branch, int branchIndex) {
        List<Node> nodes = branch.nodes();
        FlareField flare = new FlareField(branch, context.flares(branch), context.scale(), resolver, context.seed);
        // A trunk keeps the cross-section it starts with however far it leans, as stacked discs that step sideways.
        double[] base = branch.level() == 0 ? atGround(nodes) : null;
        double arc = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double length = b.position().sub(a.position()).length();
            if (context.segmentClass(branch, i, arc) == ShapeClass.FULL) {
                GrainAxis axis = axisOf(b.position().sub(a.position()));
                for (int[] voxel : VoxelPaths.sixConnected(a.position(), b.position())) {
                    markFull(voxel[0], voxel[1], voxel[2], axis, branchIndex);
                }
                fillCone(a, b, length, arc, axis, branchIndex, flare, branch.level() == 0 && i == 0, branch.level() == 0 && context.tracksTrunkSurface(), base);
            }
            arc += length;
        }
    }

    /**
     * Fills every voxel whose center lies within the segment's radius (widened by flares), measured from the nearest
     * point on the segment. For the trunk it also records how far each nearby voxel lies inside the surface, for
     * smoothing. The first trunk segment gets a flat base so nothing pokes below the ground.
     *
     * @param a            Segment start.
     * @param b            Segment end.
     * @param length       Segment length.
     * @param arc          Distance along the branch to the segment's start.
     * @param axis         Log grain for the segment.
     * @param branchIndex  Branch's position in the skeleton, recorded as each block's owner.
     * @param flare        Root flares that widen the radius near the base.
     * @param flatBase     Whether to cut the cone off flat at its start.
     * @param trackSurface Whether to record how far voxels lie inside the surface, for smoothing.
     * @param base         Where the trunk starts, as {x, z}, when a steep segment is filled as stacked discs, or null.
     */
    private void fillCone(Node a, Node b, double length, double arc, GrainAxis axis, int branchIndex, FlareField flare, boolean flatBase, boolean trackSurface, double[] base) {
        Vector3d p = a.position();
        Vector3d q = b.position();
        double reach = Math.max(a.radius(), b.radius()) * flare.maximumScale(arc);
        if (!(reach <= GenerationBudget.WORLD_LIMIT)) {
            throw new GenerationLimitException("wood radius is too large");
        }
        if (trackSurface) {
            reach += SURFACE_MARGIN;
        }
        budget.charge((Math.abs(q.x() - p.x()) + 2 * reach + 2) * (Math.abs(q.y() - p.y()) + 2 * reach + 2) * (Math.abs(q.z() - p.z()) + 2 * reach + 2));
        int minX = (int) Math.floor(Math.min(p.x(), q.x()) - reach);
        int maxX = (int) Math.floor(Math.max(p.x(), q.x()) + reach);
        int minY = (int) Math.floor(Math.min(p.y(), q.y()) - reach);
        int maxY = (int) Math.floor(Math.max(p.y(), q.y()) + reach);
        int minZ = (int) Math.floor(Math.min(p.z(), q.z()) - reach);
        int maxZ = (int) Math.floor(Math.max(p.z(), q.z()) + reach);
        double abX = q.x() - p.x();
        double abY = q.y() - p.y();
        double abZ = q.z() - p.z();
        double denominator = abX * abX + abY * abY + abZ * abZ;
        boolean discs = base != null && Math.abs(abY) > STEEP * Math.sqrt(denominator);
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    double cx = x + 0.5 - p.x();
                    double cy = y + 0.5 - p.y();
                    double cz = z + 0.5 - p.z();
                    double raw = denominator <= 0 ? 0 : (cx * abX + cy * abY + cz * abZ) / denominator;
                    if (flatBase && raw < 0) {
                        continue;
                    }
                    double u = Math.clamp(raw, 0, 1);
                    double dx = cx - abX * u;
                    double dy = cy - abY * u;
                    double dz = cz - abZ * u;
                    if (discs) {
                        // The layer's own point on the axis, moved to the nearest whole block from the start, so every
                        // layer is cut the same way as the first.
                        double layer = cy / abY;
                        if (layer < -HALF_LAYER / Math.abs(abY) || layer > 1 + HALF_LAYER / Math.abs(abY)) {
                            continue;
                        }
                        u = Math.clamp(layer, 0, 1);
                        double axisX = p.x() + abX * u;
                        double axisZ = p.z() + abZ * u;
                        dx = x + 0.5 - (base[0] + Math.round(axisX - base[0]));
                        dz = z + 0.5 - (base[1] + Math.round(axisZ - base[1]));
                        dy = 0;
                    }
                    double radius = a.radius() + (b.radius() - a.radius()) * u;
                    radius *= flare.scale(arc + u * length, dx, dz);
                    double squared = dx * dx + dy * dy + dz * dz;
                    if (trackSurface) {
                        double inside = radius - Math.sqrt(squared);
                        if (inside > -SURFACE_MARGIN) {
                            trunkClearance.merge(ShapeGrid.key(x, y, z), inside, Math::max);
                        }
                    }
                    if (squared <= radius * radius) {
                        markFull(x, y, z, axis, branchIndex);
                    }
                }
            }
        }
    }

    /**
     * Places a log, or turns it into six-sided wood where a different branch crosses with another grain.
     *
     * @param axis        Log grain.
     * @param branchIndex Branch's position in the skeleton.
     */
    private void markFull(int x, int y, int z, GrainAxis axis, int branchIndex) {
        long key = ShapeGrid.key(x, y, z);
        Shape existing = grid.get(x, y, z);
        if (existing instanceof Shape.FullBlock full) {
            Integer owner = owners.get(key);
            if (full.axis() != axis && (owner == null || owner != branchIndex)) {
                grid.put(x, y, z, JUNCTION);
            }
            return;
        }
        grid.put(x, y, z, new Shape.FullBlock(axis));
        owners.put(key, branchIndex);
        context.checkVoxelLimit();
    }
}
