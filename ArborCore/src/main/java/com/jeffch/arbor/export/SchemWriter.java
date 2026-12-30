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

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jnbt.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jeffch.arbor.export.BlockBox.put;

/**
 * Writes one tree as a Sponge Schematic version 3 file, with the paste point at the bottom of the trunk.
 */
public final class SchemWriter {
    public static final int DEFAULT_DATA_VERSION = 5023;
    /**
     * Minecraft 1.21.1, the version Conquest Reforged is made for.
     */
    private static final int CONQUEST_DATA_VERSION = 3955;

    private static final int FORMAT_VERSION = 3;

    private SchemWriter() {
    }

    /**
     * The data version for a design's files: the one asked for, or 1.21.1's for a Conquest Reforged tree when that is
     * the default.
     */
    static int dataVersion(SpeciesPreset preset, int asked) {
        // shortcut: asking for the default version itself also gives 1.21.1; make it optional if someone needs that.
        return preset.shapes().conquest() && asked == DEFAULT_DATA_VERSION ? CONQUEST_DATA_VERSION : asked;
    }

    /**
     * Writes gzip-compressed NBT. The stream is finished but left open for the caller to close.
     *
     * @param out         Stream to write to.
     * @param tree        Tree to write.
     * @param name        Name stored in the file.
     * @param dataVersion Minecraft data version stored in the file.
     */
    public static void write(OutputStream out, GeneratedTree tree, String name, int dataVersion) throws IOException {
        write(out, new BlockBox(tree), name, dataVersion);
    }

    /**
     * Writes a box's blocks as gzip-compressed NBT. The stream is finished but left open for the caller to close.
     *
     * @param out         Stream to write to.
     * @param box         Blocks to write, with the paste point they count from.
     * @param name        Name stored in the file.
     * @param dataVersion Minecraft data version stored in the file.
     */
    public static void write(OutputStream out, BlockBox box, String name, int dataVersion) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream(box.volume());
        int[] next = {0};
        // The data array is in the box's cell order.
        box.forEachBlock((state, cell) -> {
            // Fill the gap since the previous block with air.
            for (; next[0] < cell; next[0]++) {
                data.write(0);
            }
            writeVarInt(data, box.id(state));
            next[0]++;
        });
        for (; next[0] < box.volume(); next[0]++) {
            data.write(0);
        }

        // Assemble the NBT layout the format expects: Schematic > Metadata, size, Offset and Blocks > Palette, Data.
        // Offset places the box relative to the paste point, so pasting puts the trunk base where the player stands.
        Map<String, Tag> blocks = new HashMap<>();
        put(blocks, paletteTag(box.palette()));
        put(blocks, new ByteArrayTag("Data", data.toByteArray()));

        Map<String, Tag> metadata = new HashMap<>();
        put(metadata, new StringTag("Name", name));
        put(metadata, new LongTag("Date", System.currentTimeMillis()));
        put(metadata, new LongTag("Seed", box.seed()));

        Map<String, Tag> schematic = new HashMap<>();
        put(schematic, new IntTag("Version", FORMAT_VERSION));
        put(schematic, new IntTag("DataVersion", dataVersion));
        put(schematic, new CompoundTag("Metadata", metadata));
        put(schematic, new ShortTag("Width", (short) box.width));
        put(schematic, new ShortTag("Height", (short) box.height));
        put(schematic, new ShortTag("Length", (short) box.length));
        put(schematic, new IntArrayTag("Offset", box.offset));
        put(schematic, new CompoundTag("Blocks", blocks));

        Map<String, Tag> root = new HashMap<>();
        put(root, new CompoundTag("Schematic", schematic));
        BlockBox.writeGzip(out, root);
    }

    /**
     * The block at the bottom of the trunk, which becomes the paste point. A tree with several trunks uses the middle
     * of their bases, at the height of the lowest one. On sloped ground it is the ground under that middle point.
     *
     * @param tree Tree to look at.
     */
    public static int[] origin(GeneratedTree tree) {
        return origin(tree.skeleton(), tree.ground());
    }

    /**
     * As above, for a skeleton that has no blocks yet.
     */
    public static int[] origin(Skeleton skeleton, GroundPlane ground) {
        List<Branch> trunks = skeleton.branches().stream().filter(branch -> branch.level() == 0).toList();
        if (trunks.isEmpty()) {
            return new int[3];
        }
        double x = 0;
        double z = 0;
        double y = Double.POSITIVE_INFINITY;
        for (Branch trunk : trunks) {
            Vector3d base = ground.alongNormalToGround(trunk.nodes().get(0).position());
            x += base.x();
            z += base.z();
            y = Math.min(y, base.y());
        }
        int blockX = (int) Math.floor(x / trunks.size());
        int blockZ = (int) Math.floor(z / trunks.size());
        if (!ground.flat()) {
            y = ground.heightAt(blockX + 0.5, blockZ + 0.5);
        }
        return new int[]{blockX, (int) Math.floor(y), blockZ};
    }

    /**
     * The palette as an NBT compound mapping each block state to its number.
     *
     * @param palette Block states in number order.
     */
    private static CompoundTag paletteTag(List<String> palette) {
        Map<String, Tag> entries = new HashMap<>();
        for (int id = 0; id < palette.size(); id++) {
            put(entries, new IntTag(palette.get(id), id));
        }
        return new CompoundTag("Palette", entries);
    }

    /**
     * Writes a palette number as the format's variable-length integer: seven bits per byte, lowest first, with the
     * top bit set on every byte except the last.
     *
     * @param out   Stream to write to.
     * @param value Palette number.
     */
    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        int remaining = value;
        while ((remaining & ~0x7F) != 0) {
            out.write((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        out.write(remaining);
    }
}
