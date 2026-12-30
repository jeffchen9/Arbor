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

import org.jnbt.*;

import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jeffch.arbor.export.BlockBox.put;

/**
 * Writes one tree as a Litematica schematic with one region, placed so the schematic's origin is the bottom of the
 * trunk.
 */
public final class LitematicWriter {
    private static final int VERSION = 6;
    private static final int SUB_VERSION = 1;

    private LitematicWriter() {
    }

    /**
     * Writes gzip-compressed NBT.
     *
     * @param out         Stream to write to.
     * @param box         Blocks to write, with the paste point they count from.
     * @param name        Schematic and region name.
     * @param dataVersion Minecraft data version stored in the file.
     */
    static void write(OutputStream out, BlockBox box, String name, int dataVersion) throws IOException {
        List<Tag> palette = box.palette().stream().<Tag>map(BlockBox::stateTag).toList();

        // Palette numbers packed end to end, lowest bits first, so one may run on into the next long. Air is 0.
        int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(palette.size() - 1));
        long[] states = new long[(int) (((long) box.volume() * bits + Long.SIZE - 1) / Long.SIZE)];
        int[] blocks = {0};
        box.forEachBlock((state, cell) -> {
            long start = (long) cell * bits;
            int word = (int) (start / Long.SIZE);
            int shift = (int) (start % Long.SIZE);
            long id = box.id(state);
            states[word] |= id << shift;
            if (shift + bits > Long.SIZE) {
                states[word + 1] |= id >>> (Long.SIZE - shift);
            }
            blocks[0]++;
        });

        // A positive size runs from the position upwards on every axis.
        Map<String, Tag> region = new LinkedHashMap<>();
        put(region, xyz("Position", box.offset[0], box.offset[1], box.offset[2]));
        put(region, xyz("Size", box.width, box.height, box.length));
        put(region, new ListTag("BlockStatePalette", CompoundTag.class, palette));
        put(region, new LongArrayTag("BlockStates", states));
        for (String list : new String[]{"TileEntities", "Entities", "PendingBlockTicks", "PendingFluidTicks"}) {
            put(region, new ListTag(list, CompoundTag.class, List.of()));
        }

        long now = System.currentTimeMillis();
        Map<String, Tag> metadata = new LinkedHashMap<>();
        put(metadata, new StringTag("Name", name));
        put(metadata, new StringTag("Author", "Arbor"));
        put(metadata, new StringTag("Description", "Seed " + box.seed()));
        put(metadata, new IntTag("RegionCount", 1));
        put(metadata, new IntTag("TotalVolume", box.volume()));
        put(metadata, new IntTag("TotalBlocks", blocks[0]));
        put(metadata, new LongTag("TimeCreated", now));
        put(metadata, new LongTag("TimeModified", now));
        put(metadata, xyz("EnclosingSize", box.width, box.height, box.length));

        Map<String, Tag> root = new LinkedHashMap<>();
        put(root, new IntTag("Version", VERSION));
        put(root, new IntTag("SubVersion", SUB_VERSION));
        put(root, new IntTag("MinecraftDataVersion", dataVersion));
        put(root, new CompoundTag("Metadata", metadata));
        put(root, new CompoundTag("Regions", Map.of(name, new CompoundTag(name, region))));
        BlockBox.writeGzip(out, root);
    }

    private static CompoundTag xyz(String name, int x, int y, int z) {
        Map<String, Tag> position = new LinkedHashMap<>();
        put(position, new IntTag("x", x));
        put(position, new IntTag("y", y));
        put(position, new IntTag("z", z));
        return new CompoundTag(name, position);
    }
}
