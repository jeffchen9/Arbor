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

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Node;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Places fences and closed gates along branches' fence-thin segments, each linked to its neighbors along the branch.
 */
final class FencePlacer {
    private static final int MAX_TIP_DROP = 2;

    private final WoodContext context;
    private final VoxelSettings settings;
    private final long seed;
    private final ShapeGrid grid;
    private final GenerationBudget budget;
    private final @Nullable DensityField density;
    private final ShapeAvailability availability;
    /** A dead tree's wood, which no leaves hide. */
    private final boolean bare;

    /**
     * @param context The voxelization's shared state and rules.
     */
    FencePlacer(WoodContext context) {
        this.context = context;
        settings = context.settings;
        seed = context.seed;
        grid = context.grid;
        budget = context.budget;
        density = context.density;
        availability = context.availability;
        bare = context.dead;
    }

    /**
     * A fence with arms toward the previous and next blocks of its branch.
     *
     * @param back       Step to the previous block, or null.
     * @param ahead      Step to the next block, or null.
     * @param aheadUsesX For a diagonal step ahead, whether its arm points along x.
     * @param backUsesX  For a diagonal step back, whether its arm points along x.
     */
    private static Shape.Fence fenceFor(int[] back, int[] ahead, boolean aheadUsesX, boolean backUsesX) {
        boolean[] arms = new boolean[4];
        if (ahead != null) {
            addArm(arms, ahead, aheadUsesX);
        }
        if (back != null) {
            addArm(arms, back, backUsesX);
        }
        return new Shape.Fence(arms[Direction.NORTH.ordinal()], arms[Direction.EAST.ordinal()], arms[Direction.SOUTH.ordinal()], arms[Direction.WEST.ordinal()]);
    }

    /**
     * Adds the arm toward a neighboring block. A diagonal step uses one arm from each end to form a corner.
     *
     * @param arms    North, east, south and west arms, by direction order; one is set.
     * @param step    Step to the neighbor.
     * @param preferX For a diagonal step, whether to use the x arm rather than the z arm.
     */
    private static void addArm(boolean[] arms, int[] step, boolean preferX) {
        if (step[0] == 0 && step[2] == 0) {
            return;
        }
        boolean useX = step[0] != 0 && (step[2] == 0 || preferX);
        Direction side = useX ? (step[0] > 0 ? Direction.EAST : Direction.WEST) : (step[2] > 0 ? Direction.SOUTH : Direction.NORTH);
        arms[side.ordinal()] = true;
    }

    /**
     * The rail axis for a mini branch: one clear horizontal axis, no corner, and at least one level step.
     *
     * @param back  Step to the previous block, or null.
     * @param ahead Step to the next block, or null.
     */
    private static Direction railAlong(int[] back, int[] ahead) {
        Direction backAxis = back == null ? null : railAxis(back);
        Direction aheadAxis = ahead == null ? null : railAxis(ahead);
        if (backAxis == null && aheadAxis == null) {
            return null;
        }
        if (backAxis != null && aheadAxis != null && backAxis != aheadAxis) {
            return null;
        }
        boolean level = (back != null && back[1] == 0) || (ahead != null && ahead[1] == 0);
        if (!level) {
            return null;
        }
        return aheadAxis != null ? aheadAxis : backAxis;
    }

    /**
     * EAST for a step purely along x, NORTH for one purely along z, otherwise null.
     *
     * @param step Step between blocks.
     */
    private static Direction railAxis(int[] step) {
        if (step[0] != 0 && step[2] == 0) {
            return Direction.EAST;
        }
        return step[2] != 0 && step[0] == 0 ? Direction.NORTH : null;
    }

    /**
     * One of the two sides at right angles to a rail axis.
     *
     * @param rail  Rail axis.
     * @param first Whether to take the first side (north or east) rather than the second.
     */
    private static Direction perpendicular(Direction rail, boolean first) {
        if (rail.isXAxis()) {
            return first ? Direction.NORTH : Direction.SOUTH;
        }
        return first ? Direction.EAST : Direction.WEST;
    }

    /**
     * Places fences along a branch's fence-thin segments, linked to their neighbors, with occasional closed gates on
     * straight level runs. Some voxels are skipped, by the coverage setting, to thin out busy twigs.
     *
     * @param branch Branch to place.
     */
    void rasterizeThin(Branch branch) {
        TreeRandom random = TreeRandom.forPath(seed, branch.pathId() + "#thin");
        List<int[]> path = thinPath(branch);
        int count = path.size();
        boolean[] placed = new boolean[count];
        double[] gateRolls = new double[count];
        double[] facingRolls = new double[count];
        double[] inWallRolls = new double[count];
        boolean[] flippedCorner = new boolean[count];
        TreeRandom corners = TreeRandom.forPath(seed, branch.pathId() + "#corners");
        for (int i = 0; i < count; i++) {
            placed[i] = random.nextDouble() < settings.thinCoverage() || context.keepsTrunkWhole(branch);
            gateRolls[i] = random.nextDouble();
            facingRolls[i] = random.nextDouble();
            inWallRolls[i] = random.nextDouble();
            flippedCorner[i] = corners.nextDouble() < settings.voxelRandomness() * 0.5;
        }
        for (int i = 0; i < count; i++) {
            if (!placed[i]) {
                continue;
            }
            int[] back = stepTo(path, placed, i, i - 1);
            int[] ahead = stepTo(path, placed, i, i + 1);
            Direction rail = railAlong(back, ahead);
            if (rail != null && !context.keepsTrunkWhole(branch) && gateRolls[i] < settings.gateChance() && availability.gate()) {
                Direction facing = perpendicular(rail, facingRolls[i] < 0.5);
                placeThin(path.get(i), new Shape.FenceGate(facing, false, inWallRolls[i] < settings.gateInWallChance()));
            } else {
                placeThin(path.get(i), fenceFor(back, ahead, !flippedCorner[i], i > 0 && flippedCorner[i - 1]));
            }
        }
    }

    /**
     * The block step to a path neighbor that will actually hold a shape, otherwise null.
     *
     * @param path   The branch's voxels in order.
     * @param placed Which path voxels will receive a shape.
     * @param from   Index of the block.
     * @param to     Index of the neighbor.
     */
    private int[] stepTo(List<int[]> path, boolean[] placed, int from, int to) {
        if (to < 0 || to >= path.size()) {
            return null;
        }
        int[] a = path.get(from);
        int[] b = path.get(to);
        int[] step = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        boolean adjacent = Math.max(Math.abs(step[0]), Math.max(Math.abs(step[1]), Math.abs(step[2]))) == 1;
        return adjacent && (placed[to] || grid.get(b[0], b[1], b[2]) != null) ? step : null;
    }

    /**
     * The voxels a branch's fence segments pass through, stopping where the tip becomes leaves, trimmed back to the
     * canopy, and with a random few blocks dropped from the tip.
     *
     * @param branch Branch to trace.
     */
    private List<int[]> thinPath(Branch branch) {
        List<Node> nodes = branch.nodes();
        List<int[]> path = new ArrayList<>();
        double arc = 0;
        int impliedStart = Math.min(context.impliedStart(branch), context.canopyEnd(branch));
        for (int i = 0; i + 1 < nodes.size() && i < impliedStart; i++) {
            Vector3d a = nodes.get(i).position();
            Vector3d b = nodes.get(i + 1).position();
            if (context.segmentClass(branch, i, arc) == ShapeClass.FENCE && !b.sub(a).normalized().equals(Vector3d.ZERO)) {
                budget.charge(b.sub(a).length() + 1);
                context.checkVoxelLimit();
                // Leaves hide where a twig only touches at the corners; a bare one has to hold together.
                for (int[] voxel : bare ? VoxelPaths.sixConnected(a, b) : VoxelPaths.line(a, b)) {
                    if (path.isEmpty() || !VoxelPaths.same(path.get(path.size() - 1), voxel)) {
                        path.add(voxel);
                    }
                }
            }
            arc += b.sub(a).length();
        }
        if (!context.keepsTrunkWhole(branch) || path.stream().anyMatch(v -> context.inCanopy(v[0], v[1], v[2]))) {
            trimOutsideCanopy(path);
        }
        if (!bare && settings.voxelRandomness() > 0 && branch.level() > 0) {
            double roll = TreeRandom.forPath(seed, branch.pathId() + "#tip").nextDouble();
            int drop = (int) (roll * settings.voxelRandomness() * (MAX_TIP_DROP + 1));
            for (int i = 0; i < drop && path.size() > 1; i++) {
                path.remove(path.size() - 1);
            }
        }
        return path;
    }

    /**
     * Removes the bare end of a thin branch, so wood does not poke out past the leaves.
     *
     * @param path The branch's voxels in order; trimmed in place.
     */
    private void trimOutsideCanopy(List<int[]> path) {
        if (density == null || density.isEmpty() || settings.tipCanopyDensity() <= 0) {
            return;
        }
        while (!path.isEmpty()) {
            int[] tip = path.get(path.size() - 1);
            if (context.inCanopy(tip[0], tip[1], tip[2])) {
                return;
            }
            path.remove(path.size() - 1);
        }
    }

    /**
     * Places a fence or gate; a fence landing on another fence merges their arms instead.
     *
     * @param voxel Position to place at.
     * @param shape Fence or gate to place.
     */
    private void placeThin(int[] voxel, Shape shape) {
        Shape existing = grid.get(voxel[0], voxel[1], voxel[2]);
        if (existing instanceof Shape.Fence fence && shape instanceof Shape.Fence added) {
            grid.put(voxel[0], voxel[1], voxel[2], fence.merged(added));
        } else {
            grid.putIfThicker(voxel[0], voxel[1], voxel[2], shape);
        }
    }
}
