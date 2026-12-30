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
import com.jeffch.arbor.preset.PresetException;
import com.jeffch.arbor.preset.SettingField;
import com.jeffch.arbor.preset.TreeSettings;
import com.jeffch.arbor.viewer.ui.SettingNames;
import com.jeffch.arbor.viewer.ui.SettingsPanel;
import com.jeffch.arbor.viewer.ui.SimpleTreePanel;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The describe_settings tool: a design's settings listed with their names, units, ranges and current values, and what
 * each one means.
 */
public final class SettingsGuide {
    /**
     * The start of a setting path whose settings repeat per branch level, leaf set or plant layer.
     */
    private static final Pattern REPEATED = Pattern.compile("(levels|leaves|plantLayers)\\[\\d+]");
    /**
     * How a value of each kind is written in JSON, for kinds a range or option list cannot describe.
     */
    private static final Map<SettingField.Kind, String> FORMATS = Map.of(
            SettingField.Kind.PARAM, "a number, or {\"base\": n, \"treeVariance\": n, \"branchVariance\": n,"
                    + " \"profile\": CURVE}. base is the value; treeVariance is the largest random change, up or down,"
                    + " chosen once per tree; branchVariance the same, chosen per branch; profile multiplies base along"
                    + " the parent, from its base (0) to its tip (1). Keys left out are 0, and profile 1.",
            SettingField.Kind.CURVE, "a number for a flat curve, or [[t, value], ...] with t rising from 0 to 1;"
                    + " values between points are interpolated.",
            SettingField.Kind.VECTOR, "[x, y, z]; y is up.",
            SettingField.Kind.RANGE, "[min, max] with min at most max.",
            SettingField.Kind.WEIGHTS, "a block name such as \"short_grass\", or an object of block names to weights,"
                    + " such as {\"short_grass\": 3, \"tall_grass\": 1}: each is picked with the chance weight / total."
                    + " A name may carry a block state, such as \"wheat[age=7]\". list_blocks shows the names and their states.",
            SettingField.Kind.BLOCK_RULE, "one of: a block name; a WEIGHTS object, whose blocks are mixed at random,"
                    + " block by block; {\"rule\": \"noise\", \"blocks\": WEIGHTS, \"clump\": 1 to "
                    + com.jeffch.arbor.preset.BlockRule.MAX_CLUMP + "}, the same mix in patches about clump blocks"
                    + " wide; {\"rule\": \"height\", \"bands\": [{\"below\": 0.3, \"block\": \"a\"}, {\"block\": \"b\"}]},"
                    + " bands from the bottom up, each to a share of the tree's height, the last with no below; or"
                    + " {\"rule\": \"level\", \"levels\": {\"trunk\": \"a\"}, \"other\": \"b\"}, a block per branch level"
                    + " name and one for the rest. There is no \"random\" rule: a WEIGHTS object is the random mix."
                    + " \"off\" turns a type off, for every type but logs; a type left out uses the default its"
                    + " current value shows, such as follows log. Check names with list_blocks.",
            SettingField.Kind.CHOICE, "one of the allowed options, as a string.",
            SettingField.Kind.TEXTS, "a list of strings, such as [\"White birch\", \"Canoe birch\"].");

    private SettingsGuide() {
    }

    /**
     * Loads a design without building it and says what is wrong with it, if anything: the first error with what the
     * setting it names does, or the settings and blocks that load but do nothing.
     *
     * @param file Design file.
     */
    static String validate(Path file) {
        return ArborTools.guarded(() -> {
            Path absolute = file.toAbsolutePath();
            PresetDocument document;
            try {
                document = ArborTools.open(absolute);
            } catch (PresetException e) {
                // The message is "<file>: <where>: <problem>".
                String problem = e.getMessage().substring(e.getMessage().startsWith(absolute + ": ")
                        ? absolute.toString().length() + 2 : 0);
                String where = problem.contains(": ") ? problem.substring(0, problem.indexOf(": ")) : "";
                String about = SettingNames.description(where);
                String unit = SettingNames.unit(where);
                return "not valid: " + problem
                        + (about.isEmpty() ? "" : "\nWhat it does (" + SettingNames.of(where) + "): " + about
                        + (unit.isEmpty() ? "" : " Measured in " + unit + "."))
                        + "\nOnly the first error is reported; fix it and validate again.";
            }
            String ignored = document.unknown().isEmpty() ? "" : "\nWarning: these settings are unknown, so they are ignored: "
                    + String.join(", ", document.unknown()) + ". Check their spelling with describe_settings.";
            return "valid" + ignored + document.preset().unpicked().map(message -> "\nWarning: " + message
                    + " Set conquest.wood and conquest.leaves.").orElse("") + BlockLookup.blockWarning(document);
        });
    }

    /**
     * A header, one line per setting (path, readable name, unit, kind, range or options, current value), then what each
     * setting means. Levels share their settings' meanings, so each meaning is written once, by the path's last two
     * parts, which keeps the reply short. With neither a section nor a search word, the settings repeated per level,
     * leaf set and plant layer are only counted, so the caller can ask for the ones it needs.
     *
     * @param file    Tree design file.
     * @param section Path prefix such as levels, levels[2] or simple; "all" for every setting; or null.
     * @param search  Text a setting's line or meaning must contain, ignoring case; or null.
     */
    static String describeSettings(Path file, @Nullable String section, @Nullable String search) {
        return ArborTools.guarded(() -> {
            String wanted = search == null ? null : search.toLowerCase(Locale.ROOT);
            // How many settings each repeated section has, for the reply to name them.
            Map<String, Integer> repeated = new LinkedHashMap<>();
            PresetDocument document = ArborTools.open(file);
            List<String> lines = new ArrayList<>(List.of("path | name | unit | kind | allowed | current"));
            List<String> paths = new ArrayList<>();
            Set<SettingField.Kind> kinds = new TreeSet<>();
            boolean tree = document.preset().tree().kind() == TreeSettings.Kind.TREE;
            for (String line : tree ? SimpleTreePanel.describe(document) : List.<String>of()) {
                String path = line.substring(0, line.indexOf(' '));
                if (listed(path, line, section, wanted)) {
                    lines.add(line);
                    paths.add(path);
                }
            }
            List<PresetDocument.Section> sections = new ArrayList<>(document.sections(false));
            sections.addAll(tree ? document.sections(true) : SettingsPanel.usedSections(document));
            if (!document.preset().shapes().conquest()) {
                sections.addAll(document.decoratorSections());
            }
            // The editor shows the biome and the information on tabs of their own, outside the sections.
            SettingField biome = document.field("tree.biome");
            if (biome != null) {
                sections.add(new PresetDocument.Section("Biome", List.of(new PresetDocument.Group("", List.of(biome)))));
            }
            sections.add(new PresetDocument.Section("Information",
                    List.of(new PresetDocument.Group("", document.informationFields()))));
            for (PresetDocument.Section panel : sections) {
                for (PresetDocument.Group group : panel.groups()) {
                    for (SettingField field : group.fields()) {
                        Matcher part = REPEATED.matcher(field.path());
                        if (part.lookingAt()) {
                            repeated.merge(part.group(), 1, Integer::sum);
                        }
                        Object current = document.value(field.path()) != null ? document.value(field.path()) : field.fallback();
                        String range = field.options() != null && !field.options().isEmpty() ? String.join("/", field.options())
                                : field.min() < field.max() ? field.min() + ".." + field.max()
                                : FORMATS.containsKey(field.kind()) ? "see " + field.kind() + " below" : "";
                        String line = field.path() + " | " + SettingNames.of(field.path()) + " | "
                                + SettingNames.unit(field.path()) + " | " + field.kind() + " | " + range + " | current " + current;
                        if (listed(field.path(), line, section, wanted)) {
                            lines.add(line);
                            paths.add(field.path());
                            kinds.add(field.kind());
                        }
                    }
                }
            }
            String others = repeated.entrySet().stream().map(entry -> {
                Object name = document.value(entry.getKey() + ".name");
                return entry.getKey() + (name instanceof JsonNode node ? " " + node.asString() : "") + " (" + entry.getValue()
                        + " settings)";
            }).collect(Collectors.joining(", "));
            if (paths.isEmpty()) {
                return "no setting matches. Leave out section and search for the simple.* and tree-wide settings, or use"
                        + " section all, or one of: " + others + ".";
            }
            if (section == null && wanted == null && !others.isEmpty()) {
                lines.add("");
                lines.add("Not listed; ask with section (one of these, or levels, leaves, plantLayers or all) or search: "
                        + others + ".");
            }
            lines.add("");
            lines.add("What each setting does, by the last two parts of its path (levels[2].length.min is length.min):");
            java.util.Set<String> written = new java.util.HashSet<>();
            for (String path : paths) {
                String key = SettingNames.lookupKey(path);
                if (written.add(key)) {
                    lines.add(key + ": " + SettingNames.description(path));
                }
            }
            lines.add("");
            lines.add("How values are written, by kind:");
            kinds.stream().filter(FORMATS::containsKey).forEach(kind -> lines.add(kind + ": " + FORMATS.get(kind)));
            return String.join("\n", lines);
        });
    }

    private static boolean listed(String path, String line, String section, String wanted) {
        if (section == null && wanted == null) {
            return !REPEATED.matcher(path).lookingAt();
        }
        boolean inSection = section == null || section.equals("all") || path.equals(section)
                || path.startsWith(section + ".") || path.startsWith(section + "[");
        return inSection && (wanted == null
                || (line + " " + SettingNames.description(path)).toLowerCase(Locale.ROOT).contains(wanted));
    }
}
