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

package com.jeffch.arbor.export;

import org.jnbt.CompoundTag;
import org.jnbt.IntTag;
import org.jnbt.ListTag;
import org.jnbt.Tag;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jeffch.arbor.export.BlockBox.put;

/**
 * Writes one tree as a vanilla structure file, which a structure block loads. The format has no paste point: positions
 * count from the box's lowest corner. Every cell is listed, air included, so the file holds what the other formats do.
 */
public final class StructureWriter {
    private StructureWriter() {
    }

    /**
     * Writes gzip-compressed NBT.
     *
     * @param out         Stream to write to.
     * @param box         Blocks to write.
     * @param dataVersion Minecraft data version stored in the file.
     */
    static void write(OutputStream out, BlockBox box, int dataVersion) throws IOException {
        int[] cells = new int[box.volume()];
        box.forEachBlock((state, cell) -> cells[cell] = box.id(state));
        // ponytail: one tag object per cell, so memory grows with the box; stream the list if huge trees run out.
        List<Tag> blocks = new ArrayList<>(cells.length);
        for (int cell = 0; cell < cells.length; cell++) {
            Map<String, Tag> block = new LinkedHashMap<>();
            put(block, ints("pos", cell % box.width, cell / (box.width * box.length), cell / box.width % box.length));
            put(block, new IntTag("state", cells[cell]));
            blocks.add(new CompoundTag("", block));
        }

        Map<String, Tag> root = new LinkedHashMap<>();
        put(root, new IntTag("DataVersion", dataVersion));
        put(root, ints("size", box.width, box.height, box.length));
        put(root, new ListTag("palette", CompoundTag.class, box.palette().stream().<Tag>map(BlockBox::stateTag).toList()));
        put(root, new ListTag("blocks", CompoundTag.class, blocks));
        put(root, new ListTag("entities", CompoundTag.class, List.of()));
        BlockBox.writeGzip(out, root);
    }

    private static ListTag ints(String name, int x, int y, int z) {
        return new ListTag(name, IntTag.class, List.of(new IntTag("", x), new IntTag("", y), new IntTag("", z)));
    }
}
