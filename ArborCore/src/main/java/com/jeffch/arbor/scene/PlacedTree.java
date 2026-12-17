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
 * One tree planted in a scene.
 *
 * @param x       World x of the block the trunk stands on.
 * @param y       World y of the paste point: the block at the foot of the trunk.
 * @param z       World z of the block the trunk stands on.
 * @param seed    Seed this tree was grown from.
 * @param height  Height of the finished tree in blocks.
 * @param radius  Crown radius in blocks, measured from the trunk.
 */
public record PlacedTree(int x, int y, int z, long seed, int height, double radius) {
}
