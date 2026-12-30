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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Joins walls that touch the rest of the wood only at a corner. A wall branch that starts beside a trunk's corner
 * would otherwise stand next to it with a gap; one wall block between the two closes it.
 */
final class WallBridges {
    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private WallBridges() {
    }

    /**
     * Adds a bridging wall for every group of walls that is not joined to a full block through faces but stands at the
     * corner of a wooden block that is, level with it.
     *
     * @param grid The tree's shapes, with its walls pointed; changed in place.
     */
    static void apply(ShapeGrid grid) {
        long[] keys = grid.sortedKeys();
        Set<Long> joined = new HashSet<>();
        Deque<Long> open = new ArrayDeque<>();
        for (long key : keys) {
            if (grid.get(ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key)) instanceof Shape.FullBlock) {
                open.add(key);
            }
        }
        spread(grid, joined, open);
        for (long key : keys) {
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            if (joined.contains(key) || !(grid.get(x, y, z) instanceof Shape.Wall)) {
                continue;
            }
            if (bridge(grid, joined, x, y, z)) {
                open.add(key);
                spread(grid, joined, open);
            }
        }
    }

    /**
     * Marks everything wooden that touches the marked blocks through a face.
     */
    private static void spread(ShapeGrid grid, Set<Long> joined, Deque<Long> open) {
        while (!open.isEmpty()) {
            long key = open.poll();
            if (!joined.add(key)) {
                continue;
            }
            for (int[] face : FACES) {
                int x = ShapeGrid.keyX(key) + face[0];
                int y = ShapeGrid.keyY(key) + face[1];
                int z = ShapeGrid.keyZ(key) + face[2];
                if (wood(grid.get(x, y, z)) && !joined.contains(ShapeGrid.key(x, y, z))) {
                    open.add(ShapeGrid.key(x, y, z));
                }
            }
        }
    }

    private static boolean wood(Shape shape) {
        return shape instanceof Shape.FullBlock || shape instanceof Shape.Wall || shape instanceof Shape.Fence
                || shape instanceof Shape.FenceGate || shape instanceof Shape.Slab || shape instanceof Shape.Stair;
    }

    /**
     * Puts a wall between this wall and a joined block diagonally beside it, if there is room.
     *
     * @return Whether a bridge was placed.
     */
    private static boolean bridge(ShapeGrid grid, Set<Long> joined, int x, int y, int z) {
        for (Direction a : Direction.values()) {
            Direction b = a.clockwise();
            int cornerX = x + a.dx() + b.dx();
            int cornerZ = z + a.dz() + b.dz();
            if (!joined.contains(ShapeGrid.key(cornerX, y, cornerZ))) {
                continue;
            }
            // Either block beside both will do: one toward a, or one toward b.
            for (Direction[] way : new Direction[][]{{a, b}, {b, a}}) {
                int bridgeX = x + way[0].dx();
                int bridgeZ = z + way[0].dz();
                if (grid.get(bridgeX, y, bridgeZ) == null) {
                    grid.put(bridgeX, y, bridgeZ, arms(way[0].opposite(), way[1]));
                    grid.put(x, y, z, withArm((Shape.Wall) grid.get(x, y, z), way[0]));
                    if (grid.get(cornerX, y, cornerZ) instanceof Shape.Wall corner) {
                        grid.put(cornerX, y, cornerZ, withArm(corner, way[1].opposite()));
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A wall with a low arm in each of two directions.
     */
    private static Shape.Wall arms(Direction first, Direction second) {
        return withArm(withArm(new Shape.Wall(true, WallSide.NONE, WallSide.NONE, WallSide.NONE, WallSide.NONE), first), second);
    }

    static Shape.Wall withArm(Shape.Wall wall, Direction side) {
        return new Shape.Wall(wall.post(), side == Direction.NORTH ? WallSide.LOW : wall.north(),
                side == Direction.EAST ? WallSide.LOW : wall.east(), side == Direction.SOUTH ? WallSide.LOW : wall.south(),
                side == Direction.WEST ? WallSide.LOW : wall.west());
    }
}
