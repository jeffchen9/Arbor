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

import com.jeffch.arbor.export.*;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.viewer.ViewerOptions;
import com.jeffch.arbor.viewer.ViewerState;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The export and export_library tools: trees written as schematic or structure files, with the wind and sun an export
 * can bake in.
 */
public final class TreeExports {
    static final int MAX_EXPORT = 1000;
    /**
     * The environment settings an export can bake in: wind and sun, never slope, since a file is pasted later onto
     * whatever ground is there.
     */
    static final List<ViewerState.Setting> EXPORTED = ViewerState.ENVIRONMENT.stream()
            .filter(setting -> !setting.option().startsWith("--slope")).toList();
    /**
     * The range of an export's sun_pull, as for {@code arbor export --sun}.
     */
    static final double[] EXPORT_SUN = {0, 5};

    private TreeExports() {
    }

    /**
     * Writes trees with different seeds as schematic or structure files, on flat ground.
     *
     * @param file        Preset file.
     * @param count       Number of trees, 1 to {@link #MAX_EXPORT}.
     * @param folder      Output folder, or null for one named after the preset.
     * @param format      Format's extension, or null for schem.
     * @param environment Wind and sun by MCP parameter name, as {@link #EXPORTED} names them; others are ignored.
     * @param rootDepth   Blocks the trunk continues below the paste point, 0 to {@value BatchExporter#MAX_ROOT_DEPTH}.
     */
    static String export(Path file, long count, @Nullable Path folder, @Nullable String format,
                         Map<String, Double> environment, long rootDepth) {
        if (count < 1 || count > MAX_EXPORT) {
            throw new IllegalArgumentException("count must be 1 to " + MAX_EXPORT + " (at most " + MAX_EXPORT
                    + " per call)");
        }
        ExportFormat chosen = format == null ? ExportFormat.SCHEM : ExportFormat.parse(format);
        Environment baked = exportEnvironment(environment);
        int depth = rootDepth(rootDepth);
        return exported(file, folder, chosen, (preset, target) -> "wrote " + BatchExporter.export(preset, (int) count,
                target, BatchExporter.defaultName(preset), SchemWriter.DEFAULT_DATA_VERSION, chosen, baked, depth,
                done -> {
                }, () -> false) + " trees to " + target);
    }

    /**
     * Writes a library: the same number of trees at each of {@link LibraryExporter#LEVELS}, and a manifest.
     *
     * @param file      Preset file.
     * @param variants  Trees per wind level, 1 to {@link LibraryOptions#MAX_VARIANTS}.
     * @param folder    Output folder, or null for one named after the preset.
     * @param format    Format's extension, or null for schem.
     * @param rootDepth Blocks the trunk continues below the paste point, 0 to {@value BatchExporter#MAX_ROOT_DEPTH}.
     */
    static String exportLibrary(Path file, long variants, @Nullable Path folder, @Nullable String format, long rootDepth) {
        if (variants < 1 || variants > LibraryOptions.MAX_VARIANTS) {
            throw new IllegalArgumentException("variants must be 1 to " + LibraryOptions.MAX_VARIANTS);
        }
        ExportFormat chosen = format == null ? ExportFormat.SCHEM : ExportFormat.parse(format);
        int depth = rootDepth(rootDepth);
        return exported(file, folder, chosen, (preset, target) -> {
            String species = BatchExporter.defaultName(preset);
            Set<Path> before = manifests(target, species);
            int written = LibraryExporter.export(preset, (int) variants, target, SchemWriter.DEFAULT_DATA_VERSION,
                    chosen, depth, done -> {
                    }, () -> false);
            Set<Path> manifest = manifests(target, species);
            manifest.removeAll(before);
            return "wrote " + written + " trees, " + variants + " at each wind level ("
                    + LibraryExporter.LEVELS.stream().map(LibraryExporter.WindLevel::name).collect(Collectors.joining(", "))
                    + "), to " + target + (manifest.isEmpty() ? "" : "; manifest: " + manifest.iterator().next());
        });
    }

    /**
     * Runs an export into its folder, turning a file error into one line, and notes the vanilla size limit for nbt.
     *
     * @param file   Preset file.
     * @param folder Output folder, or null for one named after the preset.
     * @param format File format.
     * @param export The export.
     */
    private static String exported(Path file, Path folder, ExportFormat format, Export export) {
        return ArborTools.guarded(() -> {
            var preset = ArborTools.open(file).preset();
            Path target = (folder != null ? folder : BatchExporter.defaultFolder(preset)).toAbsolutePath();
            try {
                return export.run(preset, target) + (format == ExportFormat.NBT ? ". " + ExportFormat.NBT_LIMIT : "");
            } catch (IOException e) {
                throw new IllegalArgumentException(target + ": cannot export: " + e.getMessage());
            }
        });
    }

    /**
     * The wind and sun an export grows its trees in, each checked against its range. Without wind_strength the design's
     * own wind is kept, so wind_direction and gust are refused alone; gust defaults to {@link LibraryExporter#GUST}.
     *
     * @param byParameter Values by MCP parameter name; names not in {@link #EXPORTED} are ignored.
     */
    static Environment exportEnvironment(Map<String, Double> byParameter) {
        Map<String, Double> checked = new HashMap<>();
        for (ViewerState.Setting setting : EXPORTED) {
            Double value = byParameter.get(setting.parameter());
            if (value != null) {
                checked.put(setting.parameter(), setting.parameter().equals("sun_pull")
                        ? ViewerOptions.leafSetting("sun_pull", value, EXPORT_SUN) : setting.check(setting.parameter(), value));
            }
        }
        Double strength = checked.get("wind_strength");
        if (strength == null && (checked.containsKey("wind_direction") || checked.containsKey("gust"))) {
            throw new IllegalArgumentException("wind_direction and gust need wind_strength");
        }
        Environment.Wind wind = strength == null ? null : new Environment.Wind(checked.getOrDefault("wind_direction", 0.0),
                strength, checked.getOrDefault("gust", LibraryExporter.GUST));
        return new Environment(wind, checked.getOrDefault("sun_pull", 1.0), null);
    }

    /**
     * A root depth, refused out of range.
     *
     * @param rootDepth Blocks the trunk continues below the paste point.
     */
    private static int rootDepth(long rootDepth) {
        return (int) ViewerOptions.leafSetting("root_depth", rootDepth, new double[]{0, BatchExporter.MAX_ROOT_DEPTH});
    }

    /**
     * The library manifests of a species already in a folder.
     *
     * @param folder  Folder to look in; it need not exist.
     * @param species Species part of the file names.
     */
    private static Set<Path> manifests(Path folder, String species) throws IOException {
        if (!Files.isDirectory(folder)) {
            return new HashSet<>();
        }
        try (var files = Files.list(folder)) {
            return files.filter(path -> path.getFileName().toString().matches(Pattern.quote(species) + "_manifest\\d*\\.json"))
                    .collect(Collectors.toCollection(HashSet::new));
        }
    }

    /**
     * An export's work.
     */
    private interface Export {
        /**
         * Writes the files and returns the reply.
         *
         * @param preset Preset to export.
         * @param target Absolute folder to write into.
         */
        String run(SpeciesPreset preset, Path target) throws IOException;
    }
}
