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
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Node;

import java.util.ArrayList;
import java.util.List;

/**
 * Places wall posts along branches' wall-thick segments, then gives each wall arms toward where its branch goes.
 */
final class WallPlacer {
    private static final Shape WALL_PLACEHOLDER = new Shape.Wall(true, WallSide.NONE, WallSide.NONE, WallSide.NONE, WallSide.NONE);
    private static final int WALL_ARM_REACH = 2;

    private final WoodContext context;
    private final VoxelSettings settings;
    private final long seed;
    private final ShapeGrid grid;
    private final GenerationBudget budget;

    /**
     * @param context The voxelization's shared state and rules.
     */
    WallPlacer(WoodContext context) {
        this.context = context;
        settings = context.settings;
        seed = context.seed;
        grid = context.grid;
        budget = context.budget;
    }

    /**
     * Places a wall post on every voxel of a branch's wall-thick segments, now and then leaving a single gap so a long
     * wall branch looks less solid. A trunk that must read as one column never gets gaps.
     *
     * @param branch Branch to place.
     */
    void rasterizeWalls(Branch branch) {
        TreeRandom random = TreeRandom.forPath(seed, branch.pathId() + "#walls");
        List<Node> nodes = branch.nodes();
        double arc = 0;
        int[] previous = null;
        boolean skippedPrevious = false;
        boolean runStarted = false;
        int impliedStart = context.impliedStart(branch);
        int canopyEnd = context.canopyEnd(branch);
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Vector3d a = nodes.get(i).position();
            Vector3d b = nodes.get(i + 1).position();
            boolean impliedFence = i >= impliedStart && context.wantedClass(branch, i, arc) == ShapeClass.FENCE;
            if (i < canopyEnd && context.segmentClass(branch, i, arc) == ShapeClass.WALL && !impliedFence) {
                budget.charge(3 * (b.sub(a).length() + 1));
                context.checkVoxelLimit();
                for (int[] voxel : VoxelPaths.sixConnected(a, b)) {
                    if (previous != null && VoxelPaths.same(previous, voxel)) {
                        continue;
                    }
                    previous = voxel;
                    double roll = random.nextDouble();
                    boolean gap = !context.keepsTrunkWhole(branch) && runStarted && !skippedPrevious && roll < settings.wallGapChance();
                    runStarted = true;
                    skippedPrevious = gap;
                    if (!gap) {
                        grid.putIfThicker(voxel[0], voxel[1], voxel[2], WALL_PLACEHOLDER);
                    }
                }
            } else {
                runStarted = false;
                skippedPrevious = false;
                previous = null;
            }
            arc += b.sub(a).length();
        }
    }

    /**
     * Points each wall toward where its branch goes next, like a fence arm. The arm may reach across a wall gap
     * or a one-block rise. Walls beside each other stay separate unless a branch links them.
     *
     * @param branch Branch whose walls to connect.
     */
    void connectWalls(Branch branch) {
        List<Node> nodes = branch.nodes();
        List<int[]> path = new ArrayList<>();
        List<Boolean> isWall = new ArrayList<>();
        int impliedStart = context.impliedStart(branch);
        double arc = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Vector3d a = nodes.get(i).position();
            Vector3d b = nodes.get(i + 1).position();
            boolean impliedFence = i >= impliedStart && context.wantedClass(branch, i, arc) == ShapeClass.FENCE;
            boolean wall = context.segmentClass(branch, i, arc) == ShapeClass.WALL && !impliedFence;
            budget.charge(3 * (b.sub(a).length() + 1));
            for (int[] voxel : VoxelPaths.sixConnected(a, b)) {
                int last = path.size() - 1;
                if (last < 0 || !VoxelPaths.same(path.get(last), voxel)) {
                    path.add(voxel);
                    isWall.add(wall);
                } else if (wall) {
                    isWall.set(last, true);
                }
            }
            arc += b.sub(a).length();
        }
        for (int i = 0; i < path.size(); i++) {
            if (isWall.get(i) && grid.get(path.get(i)[0], path.get(i)[1], path.get(i)[2]) instanceof Shape.Wall) {
                pointWall(path, i, 1);
                pointWall(path, i, -1);
            }
        }
    }

    /**
     * Gives a wall an arm toward the next horizontal step of its path, in one direction, looking up to two blocks ahead.
     *
     * @param path The branch's voxels in order.
     * @param from Index of the wall.
     * @param step 1 to look forward along the path, -1 to look back.
     */
    private void pointWall(List<int[]> path, int from, int step) {
        int[] voxel = path.get(from);
        for (int j = from + step; Math.abs(j - from) <= WALL_ARM_REACH && j >= 0 && j < path.size(); j += step) {
            int[] target = path.get(j);
            if (target[0] == voxel[0] && target[2] == voxel[2]) {
                continue;
            }
            if (continuesFrom(path, j, step)) {
                for (Direction direction : Direction.values()) {
                    if (voxel[0] + direction.dx() == target[0] && voxel[2] + direction.dz() == target[2]) {
                        addWallArm(voxel, direction);
                    }
                }
            }
            return;
        }
    }

    /**
     * True when a block exists at or just past this path index, so an arm never points off a bare tip.
     *
     * @param path  The branch's voxels in order.
     * @param index Index to check from.
     * @param step  1 to look forward along the path, -1 to look back.
     */
    private boolean continuesFrom(List<int[]> path, int index, int step) {
        for (int k = 0; k <= WALL_ARM_REACH; k++) {
            int j = index + k * step;
            if (j >= 0 && j < path.size() && grid.get(path.get(j)[0], path.get(j)[1], path.get(j)[2]) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a low arm on one side of a wall.
     *
     * @param voxel     Position of the wall.
     * @param direction Side of the arm.
     */
    private void addWallArm(int[] voxel, Direction direction) {
        if (grid.get(voxel[0], voxel[1], voxel[2]) instanceof Shape.Wall(
                boolean post, WallSide north, WallSide east, WallSide south, WallSide west
        )) {
            grid.put(voxel[0], voxel[1], voxel[2], new Shape.Wall(post, direction == Direction.NORTH ? WallSide.LOW : north, direction == Direction.EAST ? WallSide.LOW : east, direction == Direction.SOUTH ? WallSide.LOW : south, direction == Direction.WEST ? WallSide.LOW : west));
        }
    }
}
