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

import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.Environment;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Snow lying on a grown tree. It gathers on foliage and logs with open sky above, deepest at the top of the crown and on
 * the side the wind blows from, and in drifts rather than evenly. Where it lies deep, thin branches turn to pale oak or
 * diorite and logs to blocks of snow; wind also plasters it to the side of trunks at least two blocks thick.
 */
public final class SnowCover {
    public static final String SNOW_BLOCK = "minecraft:snow_block";
    private static final String LAYERS = "minecraft:snow[layers=%d]";
    private static final int DEEPEST = 4;
    /**
     * Layers held back, so that a light fall leaves bare patches.
     */
    private static final double THIN = 0.3;
    private static final double WHITENS_BRANCHES = 0.4;
    private static final double WHITENS_LOGS = 0.6;
    private static final double PLASTERED = 0.3;
    private static final double STRONG_WIND = 0.08;
    private static final double DRIFT = 4;
    private static final ValueNoise3 NOISE = new ValueNoise3(0x534E4F57);
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private SnowCover() {
    }

    /**
     * The snow on a tree, as a tree of its own in the same place: snow layers to add, and blocks to put in place of the
     * tree's own.
     *
     * @param amount How much has fallen, from 0 to 1.
     * @param wind   The wind it fell in, or null for still air.
     * @param sky    Where snow falls.
     */
    public static Woodland.Tree on(Woodland.Tree tree, double amount, Environment.@Nullable Wind wind, Sky sky) {
        Map<Long, Woodland.Block> at = new HashMap<>();
        int top = 0;
        int low = Integer.MAX_VALUE;
        double radius = 1;
        boolean decays = false;
        for (Woodland.Block block : tree.blocks()) {
            if (!block.root()) {
                at.put(pack(block.x(), block.y(), block.z()), block);
                top = Math.max(top, block.y());
                low = block.foliage() ? Math.min(low, block.y()) : low;
                radius = Math.max(radius, Math.hypot(block.x(), block.z()));
                decays |= block.state().contains("persistent=false");
            }
        }
        low = low > top ? 0 : low;
        double gale = wind == null ? 0 : Math.min(1, wind.strength() / STRONG_WIND);
        // The side the snow comes from.
        Vector3d from = wind == null ? new Vector3d(0, 0, 0) : wind.vector().scale(-1);
        List<Woodland.Block> snow = new ArrayList<>();
        for (Woodland.Block block : at.values()) {
            int x = block.x();
            int y = block.y();
            int z = block.z();
            boolean log = block.state().contains("axis=") || block.state().contains("moss_block");
            Optional<String> pale = pale(block.state());
            if (!holdsSnow(block.state())) {
                continue;
            }
            if (!sky.snowsAt(tree.x() + x, tree.z() + z) || !log && !block.foliage() && pale.isEmpty()) {
                continue;
            }
            double drift = NOISE.at((tree.x() + x) / DRIFT, (tree.base() + y) / DRIFT, (tree.z() + z) / DRIFT);
            double depth = 0;
            if (!at.containsKey(pack(x, y + 1, z))) {
                double height = Math.clamp(1 - (double) (top - y) / Math.max(1, top - low), 0, 1);
                double side = 1 + 0.5 * gale * (x * from.x() + z * from.z()) / radius;
                depth = amount * (0.4 + 0.6 * height) * side * (0.5 + drift) * openness(at, x, y + 2, z, top);
            }
            boolean plastered = drift < PLASTERED * amount * gale && facesWind(at, x, y, z, from);
            if (pale.isPresent() && (depth > WHITENS_BRANCHES || plastered)) {
                snow.add(new Woodland.Block(x, y, z, pale.get()));
            } else if (log && !decays && (depth > WHITENS_LOGS || plastered)) {
                snow.add(new Woodland.Block(x, y, z, SNOW_BLOCK));
            }
            int layers = (int) Math.min(DEEPEST, Math.round((DEEPEST + 1) * depth - THIN));
            if (pale.isEmpty() && layers > 0 && !(block.foliage() && block.state().contains("facing="))) {
                snow.add(new Woodland.Block(x, y + 1, z, LAYERS.formatted(layers)));
            }
        }
        return new Woodland.Tree(tree.x(), tree.base(), tree.z(), snow);
    }

    /**
     * Whether snow can lie on a block. Of Conquest Reforged's, only full leaves and logs hold it.
     */
    public static boolean holdsSnow(String state) {
        return !state.startsWith("conquest:") || state.contains("persistent") || state.contains("_log_bark");
    }

    /**
     * How much of the sky's snow gets down to a block past what is above it in the tree, from 0 to 1.
     */
    private static double openness(Map<Long, Woodland.Block> at, int x, int from, int z, int top) {
        double open = 1;
        for (int y = from; y <= top; y++) {
            Woodland.Block block = at.get(pack(x, y, z));
            if (block != null) {
                open *= isLeaf(block) || block.state().contains("axis=") ? 0.5 : 0.8;
            }
        }
        return open;
    }

    /**
     * Whether a block is on the outside of a trunk or limb toward the wind, with a log behind it.
     */
    private static boolean facesWind(Map<Long, Woodland.Block> at, int x, int y, int z, Vector3d from) {
        for (int[] side : SIDES) {
            Woodland.Block behind = at.get(pack(x - side[0], y, z - side[1]));
            if (side[0] * from.x() + side[1] * from.z() > 0.5 && !at.containsKey(pack(x + side[0], y, z + side[1]))
                    && behind != null && behind.state().contains("axis=")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLeaf(Woodland.Block block) {
        return block.state().contains("_leaves");
    }

    /**
     * A branch block thinner than a log in the palest material its shape comes in; empty for any other block.
     */
    private static Optional<String> pale(String state) {
        for (String shape : List.of("_fence", "_wall", "_stairs", "_slab")) {
            int at = state.indexOf(shape);
            if (at >= 0) {
                return Optional.of((shape.equals("_fence") ? "minecraft:pale_oak" : "minecraft:diorite")
                        + state.substring(at));
            }
        }
        return Optional.empty();
    }

    private static long pack(int x, int y, int z) {
        return ((long) (y + (1 << 20)) << 42) | ((long) (z + (1 << 20)) << 21) | (x + (1 << 20));
    }

    /**
     * Where snow falls.
     */
    public interface Sky {
        /**
         * Whether snow falls on a column of the world.
         */
        boolean snowsAt(int x, int z);
    }
}
