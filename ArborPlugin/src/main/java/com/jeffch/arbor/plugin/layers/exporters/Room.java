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

import com.jeffch.arbor.scene.Felling;
import com.jeffch.arbor.scene.Woodland;
import com.jeffch.arbor.shape.ConquestWood;
import org.pepsoft.minecraft.Material;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.pepsoft.minecraft.Constants.MC_ICE;
import static org.pepsoft.minecraft.Constants.MC_SNOW;

/**
 * Whether a tree can stand where it was planned, given the blocks the world holds now. WorldPainter's own check turns
 * away an object when any block of it meets a substantial one, which would clear a forest of every tree whose leaves
 * touch another's; here only the trunk has to find its place. Leaves, branches and plants yield to what is there, as
 * they do when WorldPainter places them.
 */
final class Room {
    /**
     * How much of a fallen tree may run into other wood, which it lies against, and how many of its blocks into anything
     * else solid.
     */
    private static final double MOST_IN_WOOD = 0.15;
    private static final int MOST_IN_ROCK = 4;
    private static final int SOIL_DEPTH = 3;
    private static final Set<String> COVERS = Set.of("grass_block", "podzol", "mycelium", "dirt_path", "farmland",
            "snow_block", "bedrock");

    private Room() {
    }

    /**
     * Whether a bush column or cactus stands on ground and only air, water, small plants or ground cover are where its blocks go, so a
     * stack is never split.
     */
    static boolean clear(MinecraftWorld world, Woodland.Tree column) {
        if (column.base() > world.getMinHeight()
                && world.getMaterialAt(column.x(), column.z(), column.base() - 1).veryInsubstantial) {
            return false;
        }
        for (Woodland.Block block : column.blocks()) {
            Material there = world.getMaterialAt(column.x() + block.x(), column.z() + block.z(),
                    column.base() + block.y());
            if (there != Material.AIR && (!there.insubstantial || isCactusBody(there)) && !(there.veryInsubstantial && there.containsWater())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Takes a bush column or cactus back out of the world, with any snow on it.
     *
     * @return Whether it was there.
     */
    static boolean lift(MinecraftWorld world, Dimension dimension, Woodland.Tree column) {
        int top = column.base();
        for (Woodland.Block block : column.blocks()) {
            int y = column.base() + block.y();
            if (!world.getMaterialAt(column.x() + block.x(), column.z() + block.z(), y).isNamedSameAs(ArborObject.material(block.state()))) {
                return false;
            }
            top = Math.max(top, y + 1);
        }
        for (Woodland.Block block : column.blocks()) {
            int x = column.x() + block.x();
            int z = column.z() + block.z();
            int y = column.base() + block.y();
            world.setMaterialAt(x, z, y, y <= dimension.getWaterLevelAt(x, z) ? Material.WATER : Material.AIR);
        }
        if (top < world.getMaxHeight() && world.getMaterialAt(column.x(), column.z(), top).isNamed(MC_SNOW)) {
            world.setMaterialAt(column.x(), column.z(), top, Material.AIR);
        }
        return true;
    }

    /**
     * Takes out the other half of each tall plant a tree or bush column is about to replace one half of.
     */
    static void removeSplitPlants(MinecraftWorld world, Woodland.Tree tree) {
        for (Woodland.Block block : tree.blocks()) {
            removeOtherHalf(world, tree.x() + block.x(), tree.z() + block.z(), tree.base() + block.y());
        }
    }

    /**
     * Takes out the other half of each tall plant a tree's roots are about to replace one half of, and in survival the
     * plants above the roots, which would pop off the wood.
     */
    static void clearForRoots(MinecraftWorld world, Woodland.Tree tree, boolean survival) {
        for (Woodland.Block block : tree.blocks()) {
            int x = tree.x() + block.x();
            int z = tree.z() + block.z();
            int y = tree.base() + block.y();
            if (!block.root()) {
                continue;
            }
            removeOtherHalf(world, x, z, y);
            if (survival && world.getMaterialAt(x, z, y + 1).vegetation) {
                removeOtherHalf(world, x, z, y + 1);
                world.setMaterialAt(x, z, y + 1, emptied(world.getMaterialAt(x, z, y + 1)));
            }
        }
    }

    private static void removeOtherHalf(MinecraftWorld world, int x, int z, int y) {
        Material there = world.getMaterialAt(x, z, y);
        // Stairs and trapdoors have halves too.
        if (there.insubstantial && there.isPropertySet("half")) {
            int other = there.getProperty("half").equals("lower") ? y + 1 : y - 1;
            if (world.getMaterialAt(x, z, other).isNamedSameAs(there)) {
                world.setMaterialAt(x, z, other, emptied(there));
            }
        }
    }

    /**
     * Whether the ground under the trunk is there and nothing substantial stands in the way of its lowest quarter. That
     * covers rock, walls, another layer's trunk, and ground a cave or pit has taken away since the terrain was drawn.
     * The terrain itself is no obstacle: on a slope the uphill side of the trunk stands in it.
     */
    static boolean fits(MinecraftWorld world, Dimension dimension, Woodland.Tree tree) {
        if (tree.base() > world.getMinHeight() && world.getMaterialAt(tree.x(), tree.z(), tree.base() - 1).veryInsubstantial) {
            return false;
        }
        int top = 0;
        for (Woodland.Block block : tree.blocks()) {
            top = Math.max(top, block.y());
        }
        int trunk = Math.max(3, top / 4);
        for (Woodland.Block block : tree.blocks()) {
            // Roots find their own way: whatever is in one's place above ground simply stays.
            if (!block.foliage() && !block.root() && block.y() < trunk) {
                int x = tree.x() + block.x();
                int z = tree.z() + block.z();
                int y = tree.base() + block.y();
                Material there = world.getMaterialAt(x, z, y);
                if (y > dimension.getIntHeightAt(x, z) && !there.veryInsubstantial
                        && !frozenWater(dimension, there, x, z, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether a fallen tree has room: rock, walls and trunks may only touch it. What is thinner gives way.
     */
    static boolean fitsFallen(MinecraftWorld world, Dimension dimension, Woodland.Tree tree) {
        int wood = 0;
        int inWood = 0;
        int inRock = 0;
        for (Woodland.Block block : tree.blocks()) {
            int x = tree.x() + block.x();
            int z = tree.z() + block.z();
            int y = tree.base() + block.y();
            if (block.foliage() || y <= dimension.getIntHeightAt(x, z)) {
                continue;
            }
            wood++;
            Material there = world.getMaterialAt(x, z, y);
            if (!there.veryInsubstantial && !yields(there) && !frozenWater(dimension, there, x, z, y)) {
                if (there.name.endsWith("_log") || there.name.endsWith("_wood") || there.name.startsWith("conquest:")) {
                    inWood++;
                } else {
                    inRock++;
                }
            }
        }
        return inRock <= MOST_IN_ROCK && inWood <= MOST_IN_WOOD * wood;
    }

    /**
     * Takes out the leaves, twigs and plants a fallen tree came down through.
     */
    static void clearForFallen(MinecraftWorld world, Dimension dimension, Woodland.Tree tree) {
        for (Woodland.Block block : tree.blocks()) {
            int x = tree.x() + block.x();
            int z = tree.z() + block.z();
            int y = tree.base() + block.y();
            Material there = world.getMaterialAt(x, z, y);
            if (!block.foliage() && y > dimension.getIntHeightAt(x, z) && yields(there)) {
                removeOtherHalf(world, x, z, y);
                world.setMaterialAt(x, z, y, emptied(there));
            }
        }
    }

    /**
     * Whether a cactus may have grown there. WorldPainter counts these as plants that anything can replace, which would
     * cut a cactus in two.
     */
    private static boolean isCactusBody(Material there) {
        return there.isNamedOneOf("minecraft:cactus", "minecraft:melon", "minecraft:pumpkin", "minecraft:carved_pumpkin");
    }

    private static boolean gives(Material there) {
        return there.veryInsubstantial && !isCactusBody(there);
    }

    private static boolean yields(Material there) {
        return there.insubstantial || there.name.endsWith("leaves") || there.name.endsWith("_fence")
                || there.name.endsWith("_fence_gate") || there.name.endsWith("_button")
                || isConquestFoliage(there) || there.name.matches("conquest:.*_branch(_.*)?");
    }

    /**
     * Whether a block is foliage of a Conquest Reforged tree, whose names do not all end in leaves.
     */
    static boolean isConquestFoliage(Material there) {
        return there.name.matches("conquest:.*(_leaves|_needles|_leaf_|_downward_branches).*");
    }

    /**
     * The tree with the ground in its torn-out roots taken from the terrain it stood on, or left out where that has none
     * that would hold together.
     */
    static Woodland.Tree withSoil(MinecraftWorld world, Dimension dimension, Woodland.Tree tree) {
        if (tree.blocks().stream().noneMatch(block -> block.state().equals(Felling.SOIL))) {
            return tree;
        }
        int ground = dimension.getIntHeightAt(tree.x(), tree.z());
        Optional<String> soil = IntStream.rangeClosed(0, SOIL_DEPTH)
                .mapToObj(depth -> world.getMaterialAt(tree.x(), tree.z(), Math.max(world.getMinHeight(), ground - depth)))
                .filter(Room::isSoil).findFirst().map(Room::state);
        return tree.withBlocks(tree.blocks().stream().flatMap(block -> !block.state().equals(Felling.SOIL)
                ? Stream.of(block)
                : soil.map(state -> new Woodland.Block(block.x(), block.y(), block.z(), state)).stream()).toList());
    }

    /**
     * Whether ground stays in roots held up in the air: not what only covers other ground, and nothing that falls.
     */
    private static boolean isSoil(Material there) {
        String name = there.name.replace("minecraft:", "");
        return !there.insubstantial && !there.veryInsubstantial && !there.containsWater()
                && !COVERS.contains(name) && !name.endsWith("sand") && !name.endsWith("gravel")
                && !name.endsWith("concrete_powder") && !name.endsWith("ice");
    }

    private static String state(Material material) {
        Map<String, String> properties = material.getProperties();
        return properties == null || properties.isEmpty() ? material.name : material.name + properties.entrySet().stream()
                .map(property -> property.getKey() + "=" + property.getValue()).collect(Collectors.joining(",", "[", "]"));
    }

    /**
     * Whether a cactus has ground under all of its stems and room for them and its arms: nothing solid where they go or right beside them, so it
     * never grows into a tree, a rock or another cactus.
     */
    static boolean fitsCactus(MinecraftWorld world, Dimension dimension, Woodland.Tree cactus) {
        if (!fits(world, dimension, cactus)) {
            return false;
        }
        for (Woodland.Block block : cactus.blocks()) {
            int y = cactus.base() + block.y();
            if (block.foliage()) {
                // A flower would take the place of a block in another cactus, and leave what is above it hanging.
                if (y > dimension.getIntHeightAt(cactus.x() + block.x(), cactus.z() + block.z())
                        && !gives(world.getMaterialAt(cactus.x() + block.x(), cactus.z() + block.z(), y))) {
                    return false;
                }
                continue;
            }
            // Every stem needs its own ground, which a cave or pit may have taken away.
            if (y == dimension.getIntHeightAt(cactus.x() + block.x(), cactus.z() + block.z()) + 1
                    && world.getMaterialAt(cactus.x() + block.x(), cactus.z() + block.z(), y - 1).veryInsubstantial) {
                return false;
            }
            for (int[] side : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = cactus.x() + block.x() + side[0];
                int z = cactus.z() + block.z() + side[1];
                // On a slope the ground itself may be beside it.
                if (y > dimension.getIntHeightAt(x, z) && !gives(world.getMaterialAt(x, z, y))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The tree as it can stand in the water that is there now. WorldPainter waterlogs whatever can be when it places it,
     * so this only leaves out plants that cannot be under water, makes gates fences, wets the roots in the ground's
     * top block, and does all of it for Conquest Reforged's blocks, which it does not know. Ice in the way melts.
     *
     * @param column Whether it is a bush column, whose plants stand on each other.
     */
    static Woodland.Tree inWater(MinecraftWorld world, Dimension dimension, Woodland.Tree tree, boolean column) {
        List<Woodland.Block> kept = new ArrayList<>();
        Set<List<Integer>> gone = new HashSet<>();
        for (Woodland.Block block : tree.blocks().stream().sorted(Comparator.comparingInt(Woodland.Block::y)).toList()) {
            int x = tree.x() + block.x();
            int z = tree.z() + block.z();
            int y = tree.base() + block.y();
            Material there = world.getMaterialAt(x, z, y);
            if (frozenWater(dimension, there, x, z, y)) {
                world.setMaterialAt(x, z, y, Material.WATER);
                there = Material.WATER;
            }
            String state = block.state();
            Material material = ArborObject.material(state);
            boolean wet = there.containsWater();
            if (wet && state.startsWith("conquest:")) {
                Optional<String> soaked = ConquestWood.inWater(state);
                if (soaked.isEmpty()) {
                    continue;
                }
                state = soaked.get();
            } else if (wet && state.contains("_fence_gate")) {
                boolean alongX = state.contains("facing=north") || state.contains("facing=south");
                state = state.substring(0, state.indexOf("_gate")) + "[north=" + !alongX + ",east=" + alongX
                        + ",south=" + !alongX + ",west=" + alongX + "]";
            } else if (wet && material.translucent && !material.hasProperty(Material.WATERLOGGED)
                    || gone.contains(List.of(x, y - 1, z)) && material.insubstantial
                    && (column || state.contains("half=upper"))) {
                gone.add(List.of(x, y, z));
                continue;
            } else if (block.root() && !wet && material.hasProperty(Material.WATERLOGGED)
                    && world.getMaterialAt(x, z, y + 1).containsWater()) {
                state = state.endsWith("]") ? state.substring(0, state.length() - 1) + ",waterlogged=true]"
                        : state + "[waterlogged=true]";
            }
            kept.add(state.equals(block.state()) ? block : new Woodland.Block(block.x(), block.y(), block.z(), state,
                    block.foliage(), block.root()));
        }
        return new Woodland.Tree(tree.x(), tree.base(), tree.z(), kept, tree.biome(), tree.fallen());
    }

    /**
     * Whether a block is the ice Frost makes of the top of the water.
     */
    private static boolean frozenWater(Dimension dimension, Material there, int x, int z, int y) {
        return there.isNamed(MC_ICE) && y == dimension.getWaterLevelAt(x, z);
    }

    /**
     * What is left where a block is taken out.
     */
    private static Material emptied(Material there) {
        return there.containsWater() ? Material.WATER : Material.AIR;
    }
}
