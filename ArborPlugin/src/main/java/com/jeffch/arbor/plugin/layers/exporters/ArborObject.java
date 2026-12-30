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
import org.jspecify.annotations.Nullable;
import org.pepsoft.minecraft.Entity;
import org.pepsoft.minecraft.Material;
import org.pepsoft.minecraft.TileEntity;
import org.pepsoft.util.AttributeKey;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.objects.WPObject;

import javax.vecmath.Point3i;
import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One grown tree as a WorldPainter object, so WorldPainter's own code places it. This is where Arbor's axes, y up,
 * become WorldPainter's, z up.
 */
final class ArborObject implements WPObject {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final Map<String, Material> MATERIALS = new ConcurrentHashMap<>();

    private final Point3i dimensions;
    private final Point3i offset;
    private final @Nullable Material[] blocks;
    private final Map<String, Serializable> attributes = new HashMap<>();

    /**
     * The tree's roots alone, which unlike the rest of the tree are placed into the ground; empty without roots.
     */
    static Optional<ArborObject> roots(Woodland.Tree tree) {
        List<Woodland.Block> roots = tree.blocks().stream().filter(Woodland.Block::root).toList();
        if (roots.isEmpty()) {
            return Optional.empty();
        }
        ArborObject object = new ArborObject(new Woodland.Tree(tree.x(), tree.base(), tree.z(), roots));
        object.setAttribute(ATTRIBUTE_UNDERGROUND_MODE, COLLISION_MODE_ALL);
        return Optional.of(object);
    }

    /**
     * Everything of the tree but its roots; empty when it is nothing but roots.
     */
    static Optional<ArborObject> aboveRoots(Woodland.Tree tree) {
        List<Woodland.Block> rest = tree.blocks().stream().filter(block -> !block.root()).toList();
        return rest.isEmpty() ? Optional.empty()
                : Optional.of(new ArborObject(new Woodland.Tree(tree.x(), tree.base(), tree.z(), rest)));
    }

    ArborObject(Woodland.Tree tree) {
        Point3i low = new Point3i(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        Point3i high = new Point3i(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        for (Woodland.Block block : tree.blocks()) {
            low.set(Math.min(low.x, block.x()), Math.min(low.y, block.z()), Math.min(low.z, block.y()));
            high.set(Math.max(high.x, block.x()), Math.max(high.y, block.z()), Math.max(high.z, block.y()));
        }
        offset = low;
        dimensions = new Point3i(high.x - low.x + 1, high.y - low.y + 1, high.z - low.z + 1);
        blocks = new Material[Math.multiplyExact(Math.multiplyExact(dimensions.x, dimensions.y), dimensions.z)];
        for (Woodland.Block block : tree.blocks()) {
            blocks[index(block.x() - low.x, block.z() - low.y, block.y() - low.z)] =
                    material(block.state());
        }
        setAttribute(ATTRIBUTE_LEAF_DECAY_MODE, LEAF_DECAY_OFF);
        setAttribute(ATTRIBUTE_UNDERGROUND_MODE, COLLISION_MODE_NONE);
        // Room is checked by Room, which asks less of a tree than WorldPainter does.
        setAttribute(ATTRIBUTE_COLLISION_MODE, COLLISION_MODE_NONE);
        setAttribute(ATTRIBUTE_CONNECT_BLOCKS, false);
    }

    /**
     * A material from a block state such as {@code minecraft:oak_log[axis=y]}.
     */
    static Material material(String state) {
        return MATERIALS.computeIfAbsent(state, ArborObject::parse);
    }

    private static Material parse(String state) {
        int bracket = state.indexOf('[');
        Map<String, String> properties = new HashMap<>();
        if (bracket >= 0) {
            for (String property : state.substring(bracket + 1, state.length() - 1).split(",")) {
                String[] pair = property.split("=", 2);
                properties.put(pair[0], pair[1]);
            }
        }
        return Material.get(bracket < 0 ? state : state.substring(0, bracket), properties);
    }

    private int index(int x, int y, int z) {
        return (z * dimensions.y + y) * dimensions.x + x;
    }

    @Override
    public String getName() {
        return "Arbor tree";
    }

    @Override
    public void setName(String name) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Point3i getDimensions() {
        return new Point3i(dimensions);
    }

    @Override
    public Point3i getOffset() {
        return new Point3i(offset);
    }

    @Override
    public @Nullable Material getMaterial(int x, int y, int z) {
        return blocks[index(x, y, z)];
    }

    @Override
    public boolean getMask(int x, int y, int z) {
        return blocks[index(x, y, z)] != null;
    }

    @Override
    public @Nullable List<Entity> getEntities() {
        return null;
    }

    @Override
    public @Nullable List<TileEntity> getTileEntities() {
        return null;
    }

    @Override
    public void prepareForExport(Dimension dimension) {
        // The tree is grown for this export already.
    }

    @Override
    public Map<String, Serializable> getAttributes() {
        return attributes;
    }

    @Override
    public void setAttributes(@Nullable Map<String, Serializable> values) {
        attributes.clear();
        if (values != null) {
            attributes.putAll(values);
        }
    }

    @Override
    public <T extends Serializable> void setAttribute(AttributeKey<T> key, @Nullable T value) {
        if (value != null) {
            attributes.put(key.key, value);
        } else {
            attributes.remove(key.key);
        }
    }

    @Override
    @SuppressWarnings("MethodDoesntCallSuperMethod") // Never changed after it is made.
    public WPObject clone() {
        return this;
    }
}
