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

/**
 * Blocks already standing in the world that a tree has to live with: what one block is, and whether anything stands in
 * a stretch of ground at all.
 */
public interface Obstacles {
    /**
     * Light passes freely.
     */
    int NONE = 0;
    /**
     * Foliage: it dims light and lets some through.
     */
    int LEAF = 1;
    /**
     * Anything solid.
     */
    int SOLID = 2;

    /**
     * What stands in a block: {@link #NONE}, {@link #LEAF} or {@link #SOLID}.
     */
    int at(int x, int y, int z);

    /**
     * Whether anything stands in the columns of a box, ends included. A no is final, and lets trees there skip the
     * work of looking.
     */
    boolean any(int x0, int z0, int x1, int z1);

    /**
     * The highest block that is looked at; nothing above it counts.
     */
    int ceiling();
}
