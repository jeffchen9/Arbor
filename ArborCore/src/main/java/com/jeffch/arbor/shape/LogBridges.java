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
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Skeleton;

import java.util.*;

/**
 * Joins full-block wood that came apart, such as a thick bough that reaches the trunk only through thinner wood.
 * Pieces are joined only within the same trunk, so separate trunks stay separate.
 */
final class LogBridges {
    private static final int[][] NEIGHBORS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final Skeleton skeleton;
    private final ShapeGrid grid;
    private final GenerationBudget budget;
    private final boolean dead;
    private final Map<Long, Integer> owners;

    /**
     * @param context The voxelization's shared state.
     * @param owners  Which branch, by its position in the skeleton, owns each log, by packed position.
     */
    LogBridges(WoodContext context, Map<Long, Integer> owners) {
        skeleton = context.skeleton;
        grid = context.grid;
        budget = context.budget;
        dead = context.dead;
        this.owners = owners;
    }

    /**
     * Bridges every separate piece of each trunk's full blocks to its main piece.
     */
    void connectFullBlocks() {
        Set<Long> unvisited = new HashSet<>();
        List<Long> ordered = new ArrayList<>();
        for (long key : grid.sortedKeys()) {
            if (grid.get(ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key)) instanceof Shape.FullBlock) {
                unvisited.add(key);
                ordered.add(key);
            }
        }
        List<List<Long>> components = new ArrayList<>();
        for (long start : ordered) {
            if (unvisited.remove(start)) {
                components.add(flood(start, unvisited));
            }
        }
        Map<String, List<List<Long>>> byTrunk = new LinkedHashMap<>();
        for (List<Long> component : components) {
            byTrunk.computeIfAbsent(trunkOf(component.get(0)), trunk -> new ArrayList<>()).add(component);
        }
        byTrunk.forEach(this::connectComponents);
    }

    /**
     * The path of the separate trunk that owns a block, or an empty string when it has none.
     *
     * @param key Packed voxel position.
     */
    private String trunkOf(long key) {
        Integer owner = owners.get(key);
        if (owner == null) {
            return "";
        }
        String path = skeleton.branches().get(owner).pathId();
        String first = path.contains("/") ? path.substring(0, path.indexOf('/')) : path;
        if (dead) {
            // Each piece's paths start with its own name; pieces that broke apart stay apart.
            return first;
        }
        return skeleton.branches().stream().anyMatch(branch -> branch.level() == 0 && branch.pathId().equals(first)) ? first : "";
    }

    /**
     * Bridges every separate piece of one trunk's full blocks to the main piece, each by the shortest path.
     *
     * @param trunk      Path of the trunk.
     * @param components Separate pieces of the trunk's full blocks, as packed positions.
     */
    private void connectComponents(String trunk, List<List<Long>> components) {
        if (components.size() < 2) {
            return;
        }
        int mainIndex = mainComponent(components, trunk);
        List<Long> main = new ArrayList<>(surface(components.get(mainIndex)));
        for (int i = 0; i < components.size(); i++) {
            if (i != mainIndex) {
                List<Long> outer = surface(components.get(i));
                main.addAll(bridge(outer, main));
                main.addAll(outer);
            }
        }
    }

    /**
     * Every full block connected to {@code start} through shared faces, taking each from {@code unvisited}.
     *
     * @param start     Packed position to start from.
     * @param unvisited Blocks not yet assigned to a piece; those reached are removed.
     */
    private List<Long> flood(long start, Set<Long> unvisited) {
        List<Long> component = new ArrayList<>();
        ArrayDeque<Long> queue = new ArrayDeque<Long>();
        queue.add(start);
        while (!queue.isEmpty()) {
            long key = queue.poll();
            component.add(key);
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            for (int[] step : NEIGHBORS) {
                long next = ShapeGrid.key(x + step[0], y + step[1], z + step[2]);
                if (unvisited.remove(next)) {
                    queue.add(next);
                }
            }
        }
        return component;
    }

    /**
     * The piece holding the trunk's base, or the largest piece when none does.
     *
     * @param components Separate pieces, as packed positions.
     * @param trunk      Path of the trunk.
     */
    private int mainComponent(List<List<Long>> components, String trunk) {
        Branch root = skeleton.branches().stream().filter(branch -> branch.pathId().equals(trunk)).findFirst().orElse(skeleton.branches().get(0));
        Vector3d base = root.nodes().get(0).position();
        long rootKey = ShapeGrid.key((int) Math.floor(base.x()), (int) Math.floor(base.y()), (int) Math.floor(base.z()));
        int largest = 0;
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i).contains(rootKey)) {
                return i;
            }
            if (components.get(i).size() > components.get(largest).size()) {
                largest = i;
            }
        }
        return largest;
    }

    /**
     * The blocks of a piece with at least one face not against a full block; only these can be nearest another piece.
     *
     * @param component A piece, as packed positions.
     */
    private List<Long> surface(List<Long> component) {
        List<Long> result = new ArrayList<>();
        for (long key : component) {
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            for (int[] step : NEIGHBORS) {
                if (!(grid.get(x + step[0], y + step[1], z + step[2]) instanceof Shape.FullBlock)) {
                    result.add(key);
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Finds the closest pair of blocks between two pieces and fills a stepped line of wood between them, moving along x,
     * then y, then z.
     *
     * @param from Piece to bridge from.
     * @param to   Piece to bridge to.
     */
    private List<Long> bridge(List<Long> from, List<Long> to) {
        budget.charge((double) from.size() * to.size());
        long bestFrom = from.get(0);
        long bestTo = to.get(0);
        int best = Integer.MAX_VALUE;
        for (long a : from) {
            int ax = ShapeGrid.keyX(a);
            int ay = ShapeGrid.keyY(a);
            int az = ShapeGrid.keyZ(a);
            for (long b : to) {
                int distance = Math.abs(ax - ShapeGrid.keyX(b)) + Math.abs(ay - ShapeGrid.keyY(b)) + Math.abs(az - ShapeGrid.keyZ(b));
                if (distance < best) {
                    best = distance;
                    bestFrom = a;
                    bestTo = b;
                }
            }
        }
        List<Long> added = new ArrayList<>();
        int x = ShapeGrid.keyX(bestFrom);
        int y = ShapeGrid.keyY(bestFrom);
        int z = ShapeGrid.keyZ(bestFrom);
        int targetX = ShapeGrid.keyX(bestTo);
        int targetY = ShapeGrid.keyY(bestTo);
        int targetZ = ShapeGrid.keyZ(bestTo);
        while (x != targetX || y != targetY || z != targetZ) {
            if (x != targetX) {
                x += Integer.signum(targetX - x);
            } else if (y != targetY) {
                y += Integer.signum(targetY - y);
            } else {
                z += Integer.signum(targetZ - z);
            }
            if (!(grid.get(x, y, z) instanceof Shape.FullBlock)) {
                grid.put(x, y, z, LogRasterizer.JUNCTION);
                added.add(ShapeGrid.key(x, y, z));
            }
        }
        return added;
    }
}
