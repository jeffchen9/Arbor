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
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.BranchSampler;
import com.jeffch.arbor.skeleton.Skeleton;

import java.util.HashMap;
import java.util.Map;

/**
 * Marks where a child splits from a thin parent: an open gate on the parent's fence, or, for a child too fine for its
 * own blocks, a gate or a fence arm hinting at it.
 */
final class SplitGates {
    private static final double ARM_MINIMUM = 0.35;
    private static final double CONTINUATION_COSINE = 0.95;
    private static final double PARENT_FACING_WEIGHT = 1.5;

    private final WoodContext context;
    private final Skeleton skeleton;
    private final VoxelSettings settings;
    private final long seed;
    private final ShapeGrid grid;
    private final ShapeAvailability availability;

    /**
     * @param context The voxelization's shared state and rules.
     */
    SplitGates(WoodContext context) {
        this.context = context;
        skeleton = context.skeleton;
        settings = context.settings;
        seed = context.seed;
        grid = context.grid;
        availability = context.availability;
    }

    /**
     * The compass side a mostly horizontal direction points to, or null when it points mostly up or down.
     *
     * @param direction Direction to classify.
     */
    private static Direction splitFacing(Vector3d direction) {
        if (StrictMath.hypot(direction.x(), direction.z()) < ARM_MINIMUM) {
            return null;
        }
        if (Math.abs(direction.x()) >= Math.abs(direction.z())) {
            return direction.x() > 0 ? Direction.EAST : Direction.WEST;
        }
        return direction.z() > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /**
     * Replaces fences and closed gates where a visible child splits from its parent.
     */
    void placeSplitGates() {
        if (settings.openGateChance() <= 0 && settings.fineBranchChance() <= 0) {
            return;
        }
        Map<String, BranchSampler> samplers = new HashMap<>();
        for (Branch branch : skeleton.branches()) {
            samplers.put(branch.pathId(), new BranchSampler(branch));
        }
        for (Branch child : skeleton.branches()) {
            BranchSampler parent = child.parentPathId() == null ? null : samplers.get(child.parentPathId());
            if (parent == null || child.nodes().size() < 2) {
                continue;
            }
            Vector3d start = child.nodes().get(0).position();
            int x = (int) Math.floor(start.x());
            int y = (int) Math.floor(start.y());
            int z = (int) Math.floor(start.z());
            Shape existing = grid.get(x, y, z);
            if (!(existing instanceof Shape.Fence) && !(existing instanceof Shape.FenceGate)) {
                continue;
            }
            Vector3d parentTangent = parent.frame(child.parentT()).tangent();
            Vector3d childTangent = child.nodes().get(1).position().sub(start).normalized();
            if (context.impliedStart(child) == 0 || !continuesVisibly(child, x, y, z)) {
                placeFineBranch(child, parentTangent, childTangent, x, y, z, !context.keepsTrunkWhole(parent.branch()));
                continue;
            }
            if (context.keepsTrunkWhole(parent.branch()) || parentTangent.dot(childTangent) > CONTINUATION_COSINE) {
                continue;
            }
            Direction facing = splitFacing(parentTangent.scale(PARENT_FACING_WEIGHT).add(childTangent));
            if (facing == null) {
                continue;
            }
            TreeRandom random = TreeRandom.forPath(seed, "split/" + x + "," + y + "," + z);
            if (random.chance(settings.openGateChance())) {
                boolean inWall = random.chance(settings.gateInWallChance());
                if (availability.gate()) {
                    grid.put(x, y, z, new Shape.FenceGate(facing, true, inWall));
                }
            }
        }
    }

    /**
     * Hints at a branch too fine for its own blocks with an open gate or a fence arm on its parent.
     *
     * @param child         The fine branch.
     * @param parentTangent Parent's direction at the split.
     * @param childTangent  Child's starting direction.
     * @param x             X of the parent's block at the split.
     * @param y             Y of the parent's block at the split.
     * @param z             Z of the parent's block at the split.
     * @param allowGate     Whether an open gate may be used.
     */
    private void placeFineBranch(Branch child, Vector3d parentTangent, Vector3d childTangent, int x, int y, int z, boolean allowGate) {
        Direction side = splitFacing(childTangent);
        if (side == null || !(grid.get(x, y, z) instanceof Shape.Fence fence)) {
            return;
        }
        int nx = x + side.dx();
        int nz = z + side.dz();
        if (grid.get(nx, y, nz) != null || !context.inCanopy(nx, y, nz)) {
            return;
        }
        TreeRandom random = TreeRandom.forPath(seed, child.pathId() + "#fine");
        if (!random.chance(settings.fineBranchChance())) {
            return;
        }
        Direction facing = splitFacing(parentTangent.scale(PARENT_FACING_WEIGHT).add(childTangent));
        if (allowGate && facing != null && random.chance(settings.fineGateChance()) && availability.gate()) {
            grid.put(x, y, z, new Shape.FenceGate(facing, true, random.chance(settings.gateInWallChance())));
        } else {
            grid.put(x, y, z, FenceConnections.withArm(fence, side, true));
        }
    }

    /**
     * True when the child's first block after the split holds a shape.
     *
     * @param child The child branch.
     * @param x     X of the block at the split.
     * @param y     Y of the block at the split.
     * @param z     Z of the block at the split.
     */
    private boolean continuesVisibly(Branch child, int x, int y, int z) {
        int[] start = {x, y, z};
        for (int i = 1; i < child.nodes().size(); i++) {
            for (int[] voxel : VoxelPaths.line(child.nodes().get(i - 1).position(), child.nodes().get(i).position())) {
                if (!VoxelPaths.same(start, voxel)) {
                    return grid.get(voxel[0], voxel[1], voxel[2]) != null;
                }
            }
        }
        return false;
    }
}
