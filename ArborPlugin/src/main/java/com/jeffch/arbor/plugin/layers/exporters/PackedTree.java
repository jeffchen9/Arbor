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

package com.jeffch.arbor.plugin.layers.exporters;

import com.jeffch.arbor.scene.Woodland;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A grown tree in a few bytes a block, for the trees that wait for a neighbouring region to be exported.
 */
record PackedTree(int x, int z, int base, int[] cells, short[] kinds, String[] states, boolean[] foliage, String biome,
                  boolean fallen)
        implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final int BIAS = 512;

    static PackedTree of(Woodland.Tree tree) {
        List<Woodland.Block> blocks = tree.blocks();
        int[] cells = new int[blocks.size()];
        short[] kinds = new short[cells.length];
        Map<String, Integer> palette = new LinkedHashMap<>();
        List<Boolean> foliage = new ArrayList<>();
        for (int i = 0; i < cells.length; i++) {
            Woodland.Block block = blocks.get(i);
            int kind = palette.computeIfAbsent(block.state() + (block.foliage() ? "\u0001" : "")
                    + (block.root() ? "\u0002" : ""), key -> {
                foliage.add(key.endsWith("\u0001"));
                return foliage.size() - 1;
            });
            cells[i] = pack(block.x()) << 20 | pack(block.y()) << 10 | pack(block.z());
            kinds[i] = (short) kind;
        }
        boolean[] flags = new boolean[foliage.size()];
        for (int i = 0; i < flags.length; i++) {
            flags[i] = foliage.get(i);
        }
        // A root's state keeps its \u0002 mark, taken off again in unpack.
        return new PackedTree(tree.x(), tree.z(), tree.base(), cells, kinds,
                palette.keySet().stream().map(key -> key.replace("\u0001", "")).toArray(String[]::new), flags, tree.biome(),
                tree.fallen());
    }

    private static int pack(int offset) {
        if (offset < -BIAS || offset >= BIAS) {
            throw new IllegalArgumentException("A tree block lies " + offset + " blocks from its trunk");
        }
        return offset + BIAS;
    }

    Woodland.Tree unpack() {
        List<Woodland.Block> blocks = new ArrayList<>(cells.length);
        for (int i = 0; i < cells.length; i++) {
            String state = states[kinds[i]];
            blocks.add(new Woodland.Block((cells[i] >> 20 & 1023) - BIAS, (cells[i] >> 10 & 1023) - BIAS,
                    (cells[i] & 1023) - BIAS, state.replace("\u0002", ""), foliage[kinds[i]], state.endsWith("\u0002")));
        }
        return new Woodland.Tree(x, base, z, blocks, biome, fallen);
    }
}
