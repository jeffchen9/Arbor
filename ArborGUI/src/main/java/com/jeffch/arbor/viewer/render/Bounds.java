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

package com.jeffch.arbor.viewer.render;

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Node;
import org.joml.Vector3f;

/**
 * Axis-aligned bounds of the generated tree, with a sensible minimum size.
 */
final class Bounds {
    final Vector3f min = new Vector3f(-2, 0, -2);
    final Vector3f max = new Vector3f(3, 4, 3);

    /**
     * The box holding the skeleton, the blocks and the leaf density.
     *
     * @param tree The tree.
     */
    static Bounds of(GeneratedTree tree) {
        Bounds bounds = new Bounds();
        for (Branch branch : tree.skeleton().branches()) {
            for (Node node : branch.nodes()) {
                Vector3d p = node.position();
                bounds.include((float) p.x(), (float) p.y(), (float) p.z());
            }
        }
        if (!tree.shapes().isEmpty()) {
            int[] low = tree.shapes().min();
            int[] high = tree.shapes().max();
            bounds.include(low[0], low[1], low[2]);
            bounds.include(high[0] + 1, high[1] + 1, high[2] + 1);
        }
        if (!tree.density().isEmpty()) {
            int[] low = tree.density().min();
            int[] size = tree.density().dimensions();
            bounds.include(low[0], low[1], low[2]);
            bounds.include(low[0] + size[0], low[1] + size[1], low[2] + size[2]);
        }
        return bounds;
    }

    /**
     * Grows the box to hold a point.
     *
     * @param x Point x.
     * @param y Point y.
     * @param z Point z.
     */
    void include(float x, float y, float z) {
        min.min(new Vector3f(x, y, z));
        max.max(new Vector3f(x, y, z));
    }
}
