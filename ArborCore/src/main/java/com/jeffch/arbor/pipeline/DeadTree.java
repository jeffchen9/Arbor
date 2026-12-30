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

package com.jeffch.arbor.pipeline;

import com.jeffch.arbor.scene.Felling;

import java.util.List;

/**
 * What is left of a dead tree.
 *
 * @param standing The part that still stands; without blocks for an uprooted tree.
 * @param fallen   The logs and branches on the ground; without blocks when nothing fell or all of it is gone.
 * @param leafy    Whether it still has some leaves, which want the badlands' brown.
 * @param soil     Cells of ground held in torn-out roots, wherever no wood is.
 */
public record DeadTree(Felling.Kind kind, GeneratedTree standing, GeneratedTree fallen, boolean leafy, List<int[]> soil) {
}
