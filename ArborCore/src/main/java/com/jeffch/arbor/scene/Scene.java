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

import com.jeffch.arbor.pipeline.GeneratedTree;

import java.util.List;

/**
 * A generated preview forest: the terrain, where each tree stands, and every tree's blocks in one {@link GeneratedTree}
 * that the viewer can draw like a single tree.
 *
 * @param settings Settings it was made from.
 * @param terrain  The ground.
 * @param trees    The trees planted on it.
 * @param forest   All the trees' blocks in scene coordinates (the terrain's x and z, y up from 0), with their skeletons,
 *                 so wireframe and block views work; it has no leaf density cloud and a flat ground plane.
 * @param nanos    Time the whole scene took, in nanoseconds.
 */
public record Scene(SceneSettings settings, Terrain terrain, List<PlacedTree> trees, GeneratedTree forest, long nanos) {
}
