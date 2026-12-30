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

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.shape.BlockResolver;
import com.jeffch.arbor.shape.GrainAxis;
import com.jeffch.arbor.shape.Shape;
import com.jeffch.arbor.shape.ShapeGrid;
import org.jnbt.CompoundTag;
import org.jnbt.NBTOutputStream;
import org.jnbt.StringTag;
import org.jnbt.Tag;

import java.io.IOException;
import java.io.OutputStream;
import java.util.*;
import java.util.function.ObjIntConsumer;
import java.util.zip.GZIPOutputStream;

/**
 * A tree's blocks in the smallest box that holds them, which every file format stores. Cells are numbered by y, then z,
 * then x, and cells without a block hold air. The box can also hold roots: the trunk's bottom layer continued straight
 * down below the paste point, so a pasted tree can sink into uneven ground without showing a gap.
 */
public final class BlockBox {
    private static final int MAX_SIDE = 0xFFFF;
    private static final long MAX_VOLUME = 1L << 30;
    private static final String AIR = "minecraft:air";

    /**
     * The lowest corner from the paste point, so pasting puts the trunk base where the player stands.
     */
    final int[] offset = new int[3];
    final int width;
    final int height;
    final int length;

    private final GeneratedTree tree;
    private final BlockResolver.Cached states;
    private final int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
    private final Map<String, Integer> palette = new LinkedHashMap<>();
    /**
     * Root blocks by cell number, so they can be visited in cell order alongside the tree's own.
     */
    private final TreeMap<Integer, String> roots = new TreeMap<>();

    /**
     * A box with no roots.
     *
     * @param tree Tree to look at.
     * @throws IOException When the tree has no blocks, or too many for any of the formats.
     */
    BlockBox(GeneratedTree tree) throws IOException {
        this(tree, 0);
    }

    /**
     * @param tree      Tree to look at.
     * @param rootDepth Blocks to continue the trunk below the paste point, from 0 to
     *                  {@value BatchExporter#MAX_ROOT_DEPTH}.
     * @throws IOException When the tree has no blocks, or too many for any of the formats.
     */
    BlockBox(GeneratedTree tree, int rootDepth) throws IOException {
        BatchExporter.checkRootDepth(rootDepth);
        this.tree = tree;
        states = new BlockResolver.Cached(tree.blocks());
        // The bounding box of every shape that becomes a real block; switched-off roles leave no block.
        int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        // Each distinct block state gets a palette number in order of first use; air is always 0.
        palette.put(AIR, 0);
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            String state = states.at(shape, x, y, z);
            if (state != null) {
                palette.computeIfAbsent(state, key -> palette.size());
                int[] position = {x, y, z};
                for (int axis = 0; axis < 3; axis++) {
                    low[axis] = Math.min(low[axis], position[axis]);
                    high[axis] = Math.max(high[axis], position[axis]);
                }
            }
        });
        if (low[0] > high[0]) {
            throw new IOException("seed " + tree.seed() + " produced no blocks");
        }
        int[] origin = SchemWriter.origin(tree);
        List<int[]> rootCells = new ArrayList<>();
        List<String> rootStates = new ArrayList<>();
        if (rootDepth > 0 || !tree.roots().paths().isEmpty()) {
            addRoots(origin[1], rootDepth, rootCells, rootStates);
            for (int[] position : rootCells) {
                for (int axis = 0; axis < 3; axis++) {
                    low[axis] = Math.min(low[axis], position[axis]);
                    high[axis] = Math.max(high[axis], position[axis]);
                }
            }
        }
        width = high[0] - low[0] + 1;
        height = high[1] - low[1] + 1;
        length = high[2] - low[2] + 1;
        if (width > MAX_SIDE || height > MAX_SIDE || length > MAX_SIDE
                || (long) width * height * length > MAX_VOLUME) {
            throw new IOException("tree is too large for a schematic: " + width + " x " + height + " x " + length);
        }
        for (int axis = 0; axis < 3; axis++) {
            offset[axis] = low[axis] - origin[axis];
        }
        for (int i = 0; i < rootCells.size(); i++) {
            int[] position = rootCells.get(i);
            roots.put(cell(position[0], position[1], position[2]), rootStates.get(i));
        }
    }

    /**
     * A block state as the compound with Name and Properties that structure and litematic palettes hold.
     *
     * @param state State such as {@code minecraft:oak_log[axis=y]}.
     */
    static CompoundTag stateTag(String state) {
        int bracket = state.indexOf('[');
        Map<String, Tag> entry = new LinkedHashMap<>();
        put(entry, new StringTag("Name", bracket < 0 ? state : state.substring(0, bracket)));
        if (bracket >= 0) {
            Map<String, Tag> properties = new LinkedHashMap<>();
            for (String property : state.substring(bracket + 1, state.length() - 1).split(",")) {
                int equals = property.indexOf('=');
                put(properties, new StringTag(property.substring(0, equals), property.substring(equals + 1)));
            }
            put(entry, new CompoundTag("Properties", properties));
        }
        return new CompoundTag("", entry);
    }

    static void put(Map<String, Tag> compound, Tag tag) {
        compound.put(tag.getName(), tag);
    }

    /**
     * Writes gzip-compressed NBT, finishing the stream but leaving it open.
     *
     * @param out  Stream to write to.
     * @param root Contents of the unnamed root compound.
     */
    static void writeGzip(OutputStream out, Map<String, Tag> root) throws IOException {
        GZIPOutputStream gzip = new GZIPOutputStream(out);
        new NBTOutputStream(gzip).writeTag(new CompoundTag("", root));
        gzip.finish();
    }

    /**
     * Finds the root blocks: every wood block in the paste point's layer, which on flat ground is the bottom of the
     * trunk, continued straight down. Full blocks, fences and walls stack, so they are copied as they are, which keeps
     * thin roots thin; any other wood shape, such as a stair, becomes an upright full block of the same material.
     * Buttons, leaves and plants are not continued. Cells that already hold a block keep it.
     *
     * @param baseY     The paste point's layer.
     * @param depth     Blocks to continue downward.
     * @param positions Receives each root's position.
     * @param found     Receives each root's block state, in the same order.
     */
    private void addRoots(int baseY, int depth, List<int[]> positions, List<String> found) {
        // Surface roots go at least as deep as their own setting.
        Set<Long> rootColumns = new HashSet<>();
        tree.roots().paths().forEach(path -> path.forEach(column ->
                rootColumns.add(ShapeGrid.key(column.x(), 0, column.z()))));
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            if (y != baseY || shape instanceof Shape.Leaves || shape instanceof Shape.Foliage
                    || shape instanceof Shape.Plant plant && !plant.thin()
                    || shape instanceof Shape.DeadBush || shape instanceof Shape.Sapling || shape instanceof Shape.Button
                    || states.at(shape, x, y, z) == null) {
                return;
            }
            boolean stacks = shape instanceof Shape.FullBlock || shape instanceof Shape.Fence || shape instanceof Shape.Wall
                    || shape instanceof Shape.Plant;
            String state = stacks ? states.at(shape, x, y, z) : states.at(new Shape.FullBlock(GrainAxis.Y), x, y, z);
            if (state == null) {
                return;
            }
            int deep = rootColumns.contains(ShapeGrid.key(x, 0, z)) ? Math.max(depth, tree.roots().depth()) : depth;
            for (int below = 1; below <= deep; below++) {
                Shape there = tree.shapes().get(x, y - below, z);
                if (there == null || states.at(there, x, y - below, z) == null) {
                    palette.computeIfAbsent(state, key -> palette.size());
                    positions.add(new int[]{x, y - below, z});
                    found.add(state);
                }
            }
        });
    }

    /**
     * A position's cell number.
     */
    private int cell(int x, int y, int z) {
        return (x - low[0]) + (z - low[2]) * width + (y - low[1]) * width * length;
    }

    /**
     * The seed of the tree in the box.
     */
    long seed() {
        return tree.seed();
    }

    int volume() {
        return width * height * length;
    }

    /**
     * The block states in palette order, starting with air.
     */
    List<String> palette() {
        return new ArrayList<>(palette.keySet());
    }

    /**
     * A block state's palette number.
     *
     * @param state State in the palette.
     */
    int id(String state) {
        return palette.get(state);
    }

    /**
     * Visits every cell that holds a block, roots included, in cell order.
     *
     * @param visit Receives the block state and the cell number.
     */
    void forEachBlock(ObjIntConsumer<String> visit) {
        ArrayDeque<Map.Entry<Integer, String>> pending = new ArrayDeque<>(roots.entrySet());
        // Shapes are visited by y, then z, then x, which is cell order; roots before a shape's cell are visited first.
        tree.shapes().forEachSorted((x, y, z, shape) -> {
            String state = states.at(shape, x, y, z);
            if (state != null) {
                int cell = cell(x, y, z);
                while (!pending.isEmpty() && pending.peek().getKey() < cell) {
                    Map.Entry<Integer, String> root = pending.poll();
                    visit.accept(root.getValue(), root.getKey());
                }
                visit.accept(state, cell);
            }
        });
        for (Map.Entry<Integer, String> root : pending) {
            visit.accept(root.getValue(), root.getKey());
        }
    }
}
