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

package com.jeffch.arbor.mcp;

import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.viewer.ViewerApp;
import com.jeffch.arbor.viewer.minecraft.BlockColors;
import com.jeffch.arbor.viewer.minecraft.BlockModels;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The list_blocks and block_colors tools, and the check that a design's block names exist, all against the Minecraft
 * version the editor uses.
 */
public final class BlockLookup {
    private static final Set<String> BLOCK_RULE_KEYS = Set.of("rule", "clump", "below");
    private static final int MAX_COLORS = 120;
    private static final int MAX_STATES = 120;
    /**
     * Block names in the Minecraft version found, with that version's name, or null before the first look.
     */
    private static Map.Entry<String, Set<String>> knownBlocks;
    /**
     * Reads block states from the same version; made on first use.
     */
    private static BlockModels blockModels;
    /**
     * Reads block colors from the Minecraft textures; made on first use.
     */
    private static BlockColors blockColors;

    private BlockLookup() {
    }

    /**
     * Block names in the Minecraft version the editor uses, read once from its block states, with the version's name.
     * Null when no Minecraft assets are found.
     */
    private static Map.Entry<String, Set<String>> knownBlocks() {
        if (knownBlocks == null) {
            knownBlocks = ViewerApp.findAssets(null).map(folder -> {
                Path states = folder.resolve("assets").resolve("minecraft").resolve("blockstates");
                try (var files = Files.list(states)) {
                    Set<String> names = files.map(state -> state.getFileName().toString())
                            .filter(name -> name.endsWith(".json")).map(name -> name.substring(0, name.length() - 5))
                            .collect(Collectors.toCollection(TreeSet::new));
                    return Map.entry(folder.getFileName().toString(), names);
                } catch (IOException e) {
                    return null;
                }
            }).orElse(null);
        }
        return knownBlocks;
    }

    /**
     * Block names containing some text, from the Minecraft version the editor uses, with their states when few enough.
     *
     * @param filter Text the names must contain, such as log, leaves, _wall or sapling; empty for every block.
     */
    static String listBlocks(String filter) {
        Map.Entry<String, Set<String>> known = knownBlocks();
        if (known == null) {
            throw new IllegalArgumentException("no Minecraft installation was found, so block names cannot be listed; open"
                    + " the editor and use View > Locate Minecraft Jar");
        }
        String text = filter.toLowerCase(Locale.ROOT).strip();
        List<String> names = known.getValue().stream().filter(name -> name.contains(text)).toList();
        if (names.isEmpty()) {
            return "no block in Minecraft " + known.getKey() + " contains \"" + filter + "\"";
        }
        return names.size() + " blocks in Minecraft " + known.getKey()
                + (text.isEmpty() ? "" : " containing \"" + filter + "\"")
                + (names.size() > MAX_STATES
                ? ":\n" + String.join(", ", names) + "\nNarrow the text to at most " + MAX_STATES + " blocks to see their states."
                : ", with the states that change their look, the usual value first:\n"
                + names.stream().map(name -> name + states(name)).collect(Collectors.joining("\n")));
    }

    private static BlockModels blockModels() {
        if (blockModels == null) {
            blockModels = new BlockModels(ViewerApp.findAssets(null).orElseThrow());
        }
        return blockModels;
    }

    /**
     * A block's states as {@code [age=0|1|2|3]}, or nothing when it has one look.
     */
    private static String states(String block) {
        Map<String, List<String>> states = blockModels().states(block);
        return states.isEmpty() ? "" : states.entrySet().stream()
                .map(state -> state.getKey() + "=" + String.join("|", state.getValue()))
                .collect(Collectors.joining(", ", "[", "]"));
    }

    /**
     * The real colors of the blocks whose names contain some text, from their textures in the Minecraft version the
     * editor uses, so blocks can be matched to a photo by color rather than by name.
     *
     * @param filter Text the names must contain, such as planks, log or leaves.
     */
    static String blockColors(String filter) {
        String text = filter.toLowerCase(Locale.ROOT).strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("give text the block names must contain, such as planks, log or leaves");
        }
        Map.Entry<String, Set<String>> known = knownBlocks();
        if (known == null) {
            throw new IllegalArgumentException("no Minecraft installation was found, so block colors cannot be read; open"
                    + " the editor and use View > Locate Minecraft Jar");
        }
        if (blockColors == null) {
            blockColors = new BlockColors(ViewerApp.findAssets(null).orElseThrow());
        }
        List<String> names = known.getValue().stream().filter(name -> name.contains(text)).toList();
        if (names.size() > MAX_COLORS) {
            throw new IllegalArgumentException(names.size() + " blocks contain \"" + filter + "\"; narrow it to at most "
                    + MAX_COLORS + ", such as oak_ or _log");
        }
        List<String> lines = new ArrayList<>();
        for (String name : names) {
            blockColors.describe(name).ifPresent(colors -> lines.add(name + ": " + colors));
        }
        if (lines.isEmpty()) {
            return "no block with a texture in Minecraft " + known.getKey() + " contains \"" + filter + "\"";
        }
        return "Average texture colors in Minecraft " + known.getKey() + ", foliage and grass tinted as in plains:\n"
                + String.join("\n", lines);
    }

    /**
     * Warnings naming the design's blocks, and states of them, that the Minecraft version the editor uses does not have,
     * or nothing when they all exist or no Minecraft is found. Blocks in other mods' namespaces are not checked.
     *
     * @param document Design to check.
     */
    static String blockWarning(PresetDocument document) {
        Map.Entry<String, Set<String>> known = knownBlocks();
        if (known == null) {
            return "";
        }
        Set<String> blocks = new TreeSet<>();
        collectBlocks(ArborTools.JSON.readTree(ArborTools.read(document.file())), false, blocks);
        Set<String> unknown = new TreeSet<>();
        StringBuilder warnings = new StringBuilder();
        for (String block : blocks) {
            String name = bare(block);
            if (!known.getValue().contains(name)) {
                unknown.add(name);
                continue;
            }
            Map<String, List<String>> states = blockModels().states(name);
            BlockModels.properties(block).forEach((key, value) -> {
                if (!states.getOrDefault(key, List.of()).contains(value)) {
                    warnings.append("\nWarning: ").append(key).append("=").append(value).append(" does not change how ")
                            .append(name).append(" looks. ").append(states.isEmpty() ? "It has only one look."
                                    : "Its states are " + states(name) + ".");
                }
            });
        }
        return warnings + (unknown.isEmpty() ? "" : "\nWarning: Minecraft " + known.getKey() + " has no block named "
                + String.join(", ", unknown) + ". Look up the right names with list_blocks.");
    }

    /**
     * Adds every block name written in a design's blocks sections: the main blocks, survival blocks, plant layers and
     * decorators. Names lose any {@code minecraft:} prefix; other namespaces are skipped.
     *
     * @param node     Part of the design.
     * @param inBlocks Whether this part is inside a blocks section.
     * @param names    Collected names.
     */
    private static void collectBlocks(JsonNode node, boolean inBlocks, Set<String> names) {
        if (node.isString() && inBlocks) {
            addBlock(node.asString(), names);
        } else if (node.isArray()) {
            node.forEach(item -> collectBlocks(item, inBlocks, names));
        } else if (node.isObject()) {
            node.properties().forEach(entry -> {
                String key = entry.getKey();
                if (BLOCK_RULE_KEYS.contains(key)) {
                    return;
                }
                if (inBlocks && entry.getValue().isNumber()) {
                    addBlock(key, names);
                } else {
                    collectBlocks(entry.getValue(), inBlocks || key.equals("blocks"), names);
                }
            });
        }
    }

    private static String bare(String block) {
        return block.contains("[") ? block.substring(0, block.indexOf('[')) : block;
    }

    private static void addBlock(String block, Set<String> names) {
        String name = block;
        if (name.startsWith("minecraft:")) {
            name = name.substring("minecraft:".length());
        }
        if (!bare(name).contains(":") && !name.equals("off")) {
            names.add(name);
        }
    }
}
