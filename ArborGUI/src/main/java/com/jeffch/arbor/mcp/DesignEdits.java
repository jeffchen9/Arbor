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

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.shape.BlockResolver;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.*;

/**
 * The set_setting and edit_design tools: changes checked, applied and saved together, with a reply that says what they
 * did to the tree.
 */
public final class DesignEdits {
    private static final List<String> DECORATORS = List.of("pinecones", "vines", "moss", "fungus", "lichen");

    private DesignEdits() {
    }

    /**
     * Sets one setting and saves, or leaves the file alone when the value is invalid.
     *
     * @param file Preset file.
     * @param json New value as JSON.
     * @param seed Tree seed the reply compares the tree on, before and after.
     */
    static String setSetting(Path file, String path, String json, long seed) {
        return ArborTools.guarded(() -> {
            PresetDocument document = ArborTools.open(file);
            Optional<Snapshot> old = snapshot(document, seed);
            List<String> before = document.unknown();
            document.setJsonText(path, json);
            if (document.error() != null) {
                throw new IllegalArgumentException(document.error());
            }
            refuseNewUnknown(before, document);
            EditHistory.saved(document, "set " + path);
            return "ok\n" + effect(old, snapshot(document, seed), seed) + BlockLookup.blockWarning(document);
        });
    }

    /**
     * Applies a list of changes in order and saves once at the end. Nothing is saved if any change fails, so the design
     * is never left half edited. Each change is one of: {@code {"set": path, "value": json}}, {@code {"reset": path}},
     * {@code {"add": part, ...}} or {@code {"remove": part, ...}}, where a part is level, force, leaves, plant_layer or
     * decorator.
     *
     * @param file    Tree design file.
     * @param changes The changes, as a JSON array.
     * @param seed    Tree seed the reply compares the tree on, before and after.
     */
    static String editDesign(Path file, String changes, long seed) {
        return ArborTools.guarded(() -> {
            JsonNode list;
            try {
                list = ArborTools.JSON.readTree(changes);
            } catch (JacksonException e) {
                throw new IllegalArgumentException("changes: invalid JSON");
            }
            if (!list.isArray() || list.isEmpty()) {
                throw new IllegalArgumentException("changes must be a list with at least one change");
            }
            PresetDocument document = ArborTools.open(file);
            Optional<Snapshot> old = snapshot(document, seed);
            List<String> done = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                JsonNode change = list.get(i);
                String what = "change " + (i + 1) + " " + change;
                String result;
                List<String> before = document.unknown();
                try {
                    result = apply(document, change);
                    refuseNewUnknown(before, document);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(what + ": " + e.getMessage() + "; nothing was saved");
                }
                if (document.error() != null) {
                    throw new IllegalArgumentException(what + ": " + document.error() + "; nothing was saved");
                }
                done.add(result);
            }
            EditHistory.saved(document, String.join("; ", done));
            return "saved " + done.size() + " change" + (done.size() == 1 ? "" : "s") + ":\n" + String.join("\n", done)
                    + "\n" + effect(old, snapshot(document, seed), seed) + BlockLookup.blockWarning(document);
        });
    }

    /**
     * The design's tree on one seed, or empty when it cannot be built, which must not stop an edit.
     */
    private static Optional<Snapshot> snapshot(PresetDocument document, long seed) {
        try {
            SpeciesPreset preset = document.preset();
            GeneratedTree tree = TreeGenerator.generate(preset, seed);
            BlockResolver.Cached states = new BlockResolver.Cached(tree.blocks());
            Map<List<Integer>, String> blocks = new HashMap<>();
            tree.shapes().forEachSorted((x, y, z, shape) -> {
                String state = states.at(shape, x, y, z);
                if (state != null) {
                    blocks.put(List.of(x, y, z), state);
                }
            });
            String text = TreeSummary.describe(tree, preset);
            int counts = text.indexOf(" Blocks: ");
            return Optional.of(new Snapshot(blocks, counts < 0 ? text : text.substring(0, counts)));
        } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
            return Optional.empty();
        }
    }

    /**
     * What an edit did to the tree on one seed, so a setting that does nothing shows without a render.
     */
    private static String effect(Optional<Snapshot> before, Optional<Snapshot> after, long seed) {
        if (before.isEmpty() || after.isEmpty()) {
            return "On seed " + seed + ": cannot compare, the tree could not be built "
                    + (after.isEmpty() ? "after" : "before") + " the edit.";
        }
        Snapshot old = before.get();
        Snapshot now = after.get();
        Set<List<Integer>> positions = new HashSet<>(old.blocks().keySet());
        positions.addAll(now.blocks().keySet());
        long changed = positions.stream()
                .filter(at -> !Objects.equals(old.blocks().get(at), now.blocks().get(at))).count();
        if (changed == 0) {
            return "On seed " + seed + ": no blocks changed, so this edit does nothing on this seed (it may on others).";
        }
        String text = String.format(Locale.ROOT, "On seed %d: %,d blocks changed.", seed, changed);
        return old.numbers().equals(now.numbers()) ? text
                : text + "\nWas: " + old.numbers() + "\nNow: " + now.numbers();
    }

    /**
     * Refuses an edit that added a setting Arbor does not know, which is nearly always a typo. Unknown settings that were
     * already there do not count, even when removing a list item moves them.
     *
     * @param before   Unknown settings before the edit.
     * @param document Design after the edit.
     */
    static void refuseNewUnknown(List<String> before, PresetDocument document) {
        List<String> old = new ArrayList<>(before.stream().map(DesignEdits::anyIndex).toList());
        for (String path : document.unknown()) {
            if (!old.remove(anyIndex(path))) {
                throw new IllegalArgumentException(path + ": unknown setting");
            }
        }
    }

    private static String anyIndex(String path) {
        return path.replaceAll("\\[\\d+]", "[]");
    }

    /**
     * One change of {@link #editDesign}. Returns what it did, naming anything it added.
     *
     * @param document Design being edited.
     * @param change   The change.
     */
    private static String apply(PresetDocument document, JsonNode change) {
        if (!change.isObject()) {
            throw new IllegalArgumentException("each change must be an object");
        }
        if (change.has("set")) {
            String path = change.path("set").asString("");
            if (!change.has("value")) {
                throw new IllegalArgumentException("a set needs a value; use reset to return a setting to its default");
            }
            document.setJsonText(path, ArborTools.JSON.writeValueAsString(change.get("value")));
            return "set " + path;
        }
        if (change.has("reset")) {
            String path = change.path("reset").asString("");
            document.clear(path);
            return "reset " + path + " to its default";
        }
        boolean adding = change.has("add");
        if (!adding && !change.has("remove")) {
            throw new IllegalArgumentException("a change needs set, reset, add or remove");
        }
        String part = change.path(adding ? "add" : "remove").asString("");
        String kind = change.path("kind").asString("");
        if (document.preset().tree().cactus() != null && !part.equals("plant_layer")) {
            throw new IllegalArgumentException("a cactus has only plant_layer parts to add or remove; its stems and arms are"
                    + " the settings stems, arms and offshoots");
        }
        if (document.preset().tree().bush() != null && !part.equals("plant_layer")) {
            throw new IllegalArgumentException("a bush has only plant_layer parts to add or remove; its twigs, fences and"
                    + " leaves are the settings branches, fences and leafAmount");
        }
        return switch (part) {
            case "level" -> level(document, adding);
            case "force" -> force(document, change, adding, kind);
            case "leaves" -> leaves(document, change, adding);
            case "plant_layer" -> plantLayer(document, change, adding);
            case "decorator" -> decorator(document, adding, kind);
            default ->
                    throw new IllegalArgumentException("the part must be level, force, leaves, plant_layer or decorator");
        };
    }

    /** Adds a branch level, or removes the finest one. */
    private static String level(PresetDocument document, boolean adding) {
        if (adding) {
            document.addLevel();
            int index = document.levelCount() - 1;
            return "added level " + document.value("levels[" + index + "].name").asString() + " as levels[" + index + "]";
        }
        if (document.levelCount() <= 1) {
            throw new IllegalArgumentException("the trunk cannot be removed");
        }
        int index = document.levelCount() - 1;
        String name = document.value("levels[" + index + "].name").asString();
        document.removeLevel();
        return "removed the finest level, " + name + "; its leaves and plant layers moved to its parent";
    }

    /** Adds or removes a force. */
    private static String force(PresetDocument document, JsonNode change, boolean adding, String kind) {
        if (adding) {
            if (!PresetDocument.FORCE_KINDS.contains(kind)) {
                throw new IllegalArgumentException("kind must be one of " + PresetDocument.FORCE_KINDS);
            }
            document.addForce(kind);
            int index = size(document, "forces") - 1;
            return "added force " + document.value("forces[" + index + "].name").asString() + " as forces[" + index + "]";
        }
        int index = index(document, change, "forces");
        document.removeForce(index);
        return "removed forces[" + index + "] and every level's response to it";
    }

    /** Adds or removes a leaf set. */
    private static String leaves(PresetDocument document, JsonNode change, boolean adding) {
        if (adding) {
            String parent = change.has("parent") ? change.path("parent").asString("")
                    : document.value("levels[" + (document.levelCount() - 1) + "].name").asString();
            ArrayNode leaves = document.value("leaves") instanceof ArrayNode existing ? (ArrayNode) existing.deepCopy()
                    : ArborTools.JSON.createArrayNode();
            ObjectNode added = leaves.addObject().put("parent", parent);
            added.putObject("generation").put("mode", "absolute").put("count", 2).put("first", 0.4);
            added.put("size", 2);
            document.setJsonText("leaves", ArborTools.JSON.writeValueAsString(leaves));
            return "added leaves on " + parent + " as leaves[" + (leaves.size() - 1) + "]";
        }
        int index = index(document, change, "leaves");
        document.removeLeaves(index);
        return "removed leaves[" + index + "]";
    }

    /** Adds or removes a plant layer. */
    private static String plantLayer(PresetDocument document, JsonNode change, boolean adding) {
        if (adding) {
            document.addLayer();
            int index = document.layerCount() - 1;
            return "added plant layer " + document.value("plantLayers[" + index + "].name").asString()
                    + " as plantLayers[" + index + "]";
        }
        int index = index(document, change, "plantLayers");
        document.removeLayer(index);
        return "removed plantLayers[" + index + "]";
    }

    /** Adds or removes a decorator. */
    private static String decorator(PresetDocument document, boolean adding, String kind) {
        if (!DECORATORS.contains(kind)) {
            throw new IllegalArgumentException("kind must be one of " + DECORATORS);
        }
        if (adding) {
            document.addDecorator(kind);
            return "added decorator " + kind + " as decorators." + kind;
        }
        if (!document.hasDecorator(kind)) {
            throw new IllegalArgumentException("there is no " + kind + " decorator");
        }
        document.removeDecorator(kind);
        return "removed decorator " + kind;
    }

    private static int size(PresetDocument document, String list) {
        return document.value(list) instanceof ArrayNode array ? array.size() : 0;
    }

    /**
     * The {@code index} of a change, refused when that list has no such item.
     *
     * @param document Design being edited.
     * @param change   The change.
     * @param list     Top-level list the index points into.
     */
    private static int index(PresetDocument document, JsonNode change, String list) {
        int size = size(document, list);
        JsonNode index = change.get("index");
        if (index == null || !index.canConvertToInt() || !index.isIntegralNumber()
                || index.asInt() < 0 || index.asInt() >= size) {
            throw new IllegalArgumentException("index must be a whole number from 0 to " + (size - 1) + " for " + list
                    + (size == 0 ? ", which is empty" : ""));
        }
        return index.asInt();
    }

    /**
     * A generated tree as an edit's reply compares it.
     *
     * @param blocks  Block state at each position.
     * @param numbers The generate summary without its block and part counts.
     */
    private record Snapshot(Map<List<Integer>, String> blocks, String numbers) {
    }
}
