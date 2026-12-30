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

package com.jeffch.arbor.shape;


import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * A wood of Conquest Reforged that has sloped branches and tips as well as logs.
 *
 * @param name    Name before {@code _log}, such as mossy_oak; empty while the design has not picked one.
 * @param full    Block with bark on every side.
 * @param sloped  Name inside the sloped branch blocks.
 * @param texture Bark texture id.
 */
public record ConquestWood(String name, String full, String sloped, String texture) {
    /**
     * Stands in until the design picks a wood: its shapes show, but it has no blocks.
     */
    public static final ConquestWood UNSET = new ConquestWood("", "", "", "");
    private static final List<String> OWN_BARK = List.of("beech", "orange_pine", "mossy_acacia", "mossy_beech", "mossy_birch",
            "mossy_dark_spruce", "mossy_oak", "mossy_orange_pine");
    /** Woods whose full block is vanilla's, with vanilla's name for it. */
    private static final Map<String, String> VANILLA_BARK = Map.of("acacia", "acacia", "birch", "birch",
            "dark_spruce", "spruce", "oak", "oak");
    private static final Map<String, ConquestWood> ALL = all();
    private static final Pattern LOGGABLE = Pattern.compile("_log_(pillar|stump|vertical_quarter)");
    private static final Pattern BRANCH = Pattern.compile(
            "conquest:(?:(?:thin|thick)_)?(?:diagonal_)?(.+?)_(?:log_(?:small_|large_)?)?branch(?!es)");

    private static Map<String, ConquestWood> all() {
        List<String> names = new ArrayList<>(OWN_BARK);
        names.addAll(VANILLA_BARK.keySet());
        names.sort(null);
        Map<String, ConquestWood> woods = new LinkedHashMap<>();
        for (String name : names) {
            String vanilla = VANILLA_BARK.get(name);
            String sloped = name.replace("dark_spruce", "spruce");
            woods.put(name, vanilla != null
                    ? new ConquestWood(name, "minecraft:" + vanilla + "_wood", sloped, "minecraft:block/" + vanilla + "_log")
                    : new ConquestWood(name, "conquest:" + name + "_log_bark", sloped,
                    "conquest:block/9_organic/1_wood/" + name + "_log"));
        }
        return woods;
    }

    /**
     * How one of the mod's blocks stands in water: waterlogged, or a pillar in place of a branch, which cannot be; empty
     * for foliage that cannot be in water.
     *
     * @param state Block state of a tree's wood or leaves.
     */
    public static Optional<String> inWater(String state) {
        if (state.contains("waterlogged=false")) {
            return Optional.of(state.replace("waterlogged=false", "waterlogged=true"));
        }
        if (state.startsWith("minecraft:") || state.contains("_log_bark")) {
            return Optional.of(state);
        }
        if (LOGGABLE.matcher(state).find()) {
            return Optional.of(state.replace("]", ",waterlogged=true]"));
        }
        Matcher branch = BRANCH.matcher(state);
        // Layers 1, 4 and 2 are 4, 6 and 8 pixels wide, as the branches are.
        int layer = state.contains("_log_large_") ? 2 : state.contains(":thick_") || state.contains("_log_branch") ? 4 : 1;
        return !branch.lookingAt() ? Optional.empty() : ALL.values().stream()
                .filter(wood -> branch.group(1).equals(wood.name) || branch.group(1).equals(wood.sloped)).findFirst()
                .map(wood -> "conquest:" + wood.name + "_log_pillar[down=false,layer=" + layer + ",waterlogged=true]");
    }

    /**
     * Start of the names of this wood's twig pictures, which a number from 4 to 8 ends. Mossy woods share the plain ones.
     */
    public String twigs() {
        return sloped.replace("mossy_", "") + "_log_branches_";
    }

    /**
     * Names of every twig picture the pieces use.
     */
    public static List<String> twigPictures() {
        return ALL.values().stream().map(ConquestWood::twigs).distinct()
                .flatMap(name -> IntStream.rangeClosed(4, 8).mapToObj(number -> name + number)).toList();
    }

    /**
     * Every wood by name, in alphabetical order.
     */
    public static List<String> names() {
        return List.copyOf(ALL.keySet());
    }

    /**
     * The wood with a name, or empty when Conquest Reforged has no full set of pieces for it.
     *
     * @param name Name before {@code _log}.
     */
    public static Optional<ConquestWood> named(String name) {
        return Optional.ofNullable(ALL.get(name));
    }
}
