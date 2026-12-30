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

import com.jeffch.arbor.math.Vector3d;

import java.util.*;

/**
 * Shade cast on a grown tree by blocks that already stand in the world, such as another layer's trees. Each leaf gets
 * its light from the same sun and sky rays as {@link ForestShade}, traced through those blocks, and falls when it has
 * less than the line shade draws. It only looks at the world, never at the tree's own forest, which was shaded when the
 * tree was grown.
 */
public final class WorldShade {
    private static final double OPAQUE = Math.log(1000);
    private static final int DECAY = 6;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private WorldShade() {
    }

    /**
     * The tree with its leaves and plants thinned by the world around it.
     *
     * @param range     How far sideways a block still shades, in blocks.
     * @param tolerance The light a leaf needs at full shade.
     */
    static Woodland.Tree apply(Woodland.Tree tree, Obstacles world, Woodland.Climate climate, double tolerance,
                               int range) {
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        boolean foliage = false;
        for (Woodland.Block block : tree.blocks()) {
            foliage |= block.foliage();
            box[0] = Math.min(box[0], tree.x() + block.x());
            box[1] = Math.min(box[1], tree.z() + block.z());
            box[2] = Math.max(box[2], tree.x() + block.x());
            box[3] = Math.max(box[3], tree.z() + block.z());
        }
        if (!foliage || !world.any(box[0] - range, box[1] - range, box[2] + range, box[3] + range)) {
            return tree;
        }
        ForestShade.Ray[] rays = ForestShade.rays(climate.sunHeading(), climate.sunElevation());
        double line = ForestShade.line(climate.shade(), tolerance);
        Map<Long, Integer> tops = new HashMap<>();
        for (Woodland.Block block : tree.blocks()) {
            if (block.foliage()) {
                tops.merge(pack(block.x(), 0, block.z()), block.y(), Math::max);
            }
        }
        Set<Long> gone = new HashSet<>();
        for (Woodland.Block block : tree.blocks()) {
            if (!block.foliage() || block.y() >= tops.get(pack(block.x(), 0, block.z()))
                    || light(tree, block, world, rays, line, range) >= line) {
                continue;
            }
            gone.add(pack(block.x(), block.y(), block.z()));
            // Both halves of a tall plant go together.
            if (block.state().contains("half=lower")) {
                gone.add(pack(block.x(), block.y() + 1, block.z()));
            } else if (block.state().contains("half=upper")) {
                gone.add(pack(block.x(), block.y() - 1, block.z()));
            }
        }
        if (gone.isEmpty()) {
            return tree;
        }
        List<Woodland.Block> left = new ArrayList<>();
        for (Woodland.Block block : tree.blocks()) {
            if (!gone.contains(pack(block.x(), block.y(), block.z()))) {
                left.add(block);
            }
        }
        return new Woodland.Tree(tree.x(), tree.base(), tree.z(), undecayed(held(left)), tree.biome());
    }

    /**
     * The light reaching a leaf from the sun's arc over the day and from the sky, from 0 to 1. Rays stop once the answer
     * is sure either way against the line.
     */
    private static double light(Woodland.Tree tree, Woodland.Block block, Obstacles world, ForestShade.Ray[] rays,
                                double line, int range) {
        double x = tree.x() + block.x() + 0.5;
        double y = tree.base() + block.y() + 0.5;
        double z = tree.z() + block.z() + 0.5;
        double left = 1;
        double light = 0;
        for (ForestShade.Ray ray : rays) {
            left -= ray.weight();
            Vector3d d = ray.direction();
            double depth = 0;
            double flat = Math.hypot(d.x(), d.z());
            for (int t = 1; depth < OPAQUE; t++) {
                double py = y + t * d.y();
                if (py >= world.ceiling() || t * flat > range) {
                    break;
                }
                int medium = world.at((int) Math.floor(x + t * d.x()), (int) Math.floor(py),
                        (int) Math.floor(z + t * d.z()));
                if (medium != Obstacles.NONE) {
                    depth += (medium == Obstacles.LEAF ? ForestShade.Medium.LEAF : ForestShade.Medium.SOLID).density();
                }
            }
            light += ray.weight() * Math.exp(-Math.min(depth, OPAQUE));
            if (light >= line || light + left < line) {
                break;
            }
        }
        return light;
    }

    /**
     * Survival leaves decay unless a log is within {@value #DECAY} steps through leaves, face to face; shade can take
     * the leaves that led there, so those cut off go too. Blocks that cannot decay are all kept.
     */
    static List<Woodland.Block> undecayed(List<Woodland.Block> blocks) {
        Map<Long, Woodland.Block> leaves = new HashMap<>();
        List<Woodland.Block> reached = new ArrayList<>();
        for (Woodland.Block block : blocks) {
            if (block.state().contains("persistent=false")) {
                leaves.put(pack(block.x(), block.y(), block.z()), block);
            } else if (!block.foliage()) {
                reached.add(block);
            }
        }
        if (leaves.isEmpty()) {
            return blocks;
        }
        Set<Long> supported = new HashSet<>();
        for (int step = 0; step < DECAY; step++) {
            List<Woodland.Block> next = new ArrayList<>();
            for (Woodland.Block from : reached) {
                for (int[] side : SIDES) {
                    long key = pack(from.x() + side[0], from.y() + side[1], from.z() + side[2]);
                    Woodland.Block leaf = leaves.get(key);
                    if (leaf != null && supported.add(key)) {
                        next.add(leaf);
                    }
                }
            }
            reached = next;
        }
        return blocks.stream().filter(block -> !block.state().contains("persistent=false")
                || supported.contains(pack(block.x(), block.y(), block.z()))).toList();
    }

    /**
     * The blocks that still touch wood through foliage, corners included; shade took what held the rest.
     */
    private static List<Woodland.Block> held(List<Woodland.Block> blocks) {
        Map<Long, Woodland.Block> at = new HashMap<>();
        for (Woodland.Block block : blocks) {
            at.put(pack(block.x(), block.y(), block.z()), block);
        }
        Set<Long> held = new HashSet<>();
        ArrayDeque<Woodland.Block> queue = new ArrayDeque<>();
        for (Woodland.Block block : blocks) {
            if (!block.foliage()) {
                held.add(pack(block.x(), block.y(), block.z()));
                queue.add(block);
            }
        }
        while (!queue.isEmpty()) {
            Woodland.Block block = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long key = pack(block.x() + dx, block.y() + dy, block.z() + dz);
                        Woodland.Block next = at.get(key);
                        if (next != null && next.foliage() && held.add(key)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        return blocks.stream().filter(block -> held.contains(pack(block.x(), block.y(), block.z()))).toList();
    }

    private static long pack(int x, int y, int z) {
        return ((long) (y + (1 << 20)) << 42) | ((long) (z + (1 << 20)) << 21) | (x + (1 << 20));
    }
}
