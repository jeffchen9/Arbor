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

import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.ForceSettings;
import com.jeffch.arbor.preset.SpeciesPreset;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Exports a library of one species: the same number of trees at each of a few fixed wind levels, plus a manifest that
 * says what each file holds. Every tree leans toward +x, the canonical heading, since files are turned when they are
 * pasted, and grows on flat ground with the preset's own sun.
 */
public final class LibraryExporter {
    /**
     * The wind levels, calmest first.
     */
    public static final List<WindLevel> LEVELS = List.of(new WindLevel("calm", 0), new WindLevel("breezy", 0.02),
            new WindLevel("windy", 0.04), new WindLevel("gale", 0.08));
    /**
     * How much gusts vary every wind that is not calm.
     */
    public static final double GUST = 0.3;
    private static final double SUN_PULL = 1;
    private static final double DEGREES = 0;
    private static final int NUMBER_DIGITS = 3;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private LibraryExporter() {
    }

    /**
     * Writes {@code variantsPerLevel} trees at each wind level as {@code <species>_<level>_001.<ext>} and so on, each
     * from its own random seed, and then a manifest {@code <species>_manifest.json} listing them. Existing files are
     * never replaced: tree numbers already used are skipped, and a later manifest is numbered, as
     * {@code _manifest2.json}. No manifest is written when no tree was.
     *
     * @param preset           Preset to export.
     * @param variantsPerLevel Trees wanted at each wind level.
     * @param folder           Folder to write into.
     * @param dataVersion      Minecraft data version written into each file.
     * @param format           File format.
     * @param rootDepth        Blocks the trunk's bottom layer continues below the paste point, from 0 to
     *                         {@value BatchExporter#MAX_ROOT_DEPTH}.
     * @param progress         Receives the number of trees finished so far, over all levels; may be called from several
     *                         threads.
     * @param cancelled        Checked before each tree; when true, no further trees are started.
     * @return The number of tree files written, not counting the manifest.
     */
    public static int export(SpeciesPreset preset, int variantsPerLevel, Path folder, int dataVersion,
                             ExportFormat format, int rootDepth, IntConsumer progress, BooleanSupplier cancelled)
            throws IOException {
        if (variantsPerLevel < 1) {
            throw new IllegalArgumentException("variants per level must be at least 1");
        }
        BatchExporter.checkRootDepth(rootDepth);
        BatchExporter.checkPicked(preset);
        Files.createDirectories(folder);
        String species = BatchExporter.defaultName(preset);
        long[] seeds = BatchExporter.randomSeeds(variantsPerLevel * LEVELS.size());
        List<Entry> entries = Collections.synchronizedList(new ArrayList<>());
        int total = 0;
        for (int index = 0; index < LEVELS.size() && !cancelled.getAsBoolean(); index++) {
            WindLevel level = LEVELS.get(index);
            int before = total;
            long[] levelSeeds = Arrays.copyOfRange(seeds, index * variantsPerLevel, (index + 1) * variantsPerLevel);
            total += BatchExporter.write(preset, levelSeeds, folder, species + "_" + level.name(), NUMBER_DIGITS,
                    dataVersion, format, environment(preset, level), rootDepth, done -> progress.accept(before + done),
                    cancelled, saved -> entries.add(new Entry(level, saved)));
        }
        if (total > 0) {
            writeManifest(folder, species, preset.name(), entries, format,
                    SchemWriter.dataVersion(preset, dataVersion), rootDepth);
        }
        return total;
    }

    /**
     * The environment a level's trees grow in. A calm level only stills winds the preset has, so a preset without wind
     * grows exactly as written.
     *
     * @param preset Preset being exported.
     * @param level  Wind level.
     */
    static Environment environment(SpeciesPreset preset, WindLevel level) {
        if (level.strength() == 0) {
            boolean windy = preset.forceList().stream().anyMatch(force -> force.type() == ForceSettings.Type.WIND);
            return new Environment(windy ? new Environment.Wind(DEGREES, 0, 0) : null, SUN_PULL, null);
        }
        return new Environment(new Environment.Wind(DEGREES, level.strength(), GUST), SUN_PULL, null);
    }

    /**
     * Writes the manifest under the first free name.
     *
     * @param folder      Folder the trees went to.
     * @param species     Species part of the file names.
     * @param presetName  Species as the preset names it.
     * @param entries     Files written.
     * @param format      File format.
     * @param dataVersion Minecraft data version written into each file.
     * @param rootDepth   Blocks the trunk continues below the paste point.
     */
    private static void writeManifest(Path folder, String species, String presetName, List<Entry> entries,
                                      ExportFormat format, int dataVersion, int rootDepth) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        ArrayNode files = root.putArray("files");
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(entry -> entry.saved().file().getFileName().toString()));
        for (Entry entry : sorted) {
            BatchExporter.Saved saved = entry.saved();
            ObjectNode file = files.addObject();
            file.put("file", entry.saved().file().getFileName().toString());
            file.put("species", presetName);
            file.put("windLevel", entry.level().name());
            file.put("windStrength", entry.level().strength());
            file.put("windDegrees", DEGREES);
            file.put("sunPull", SUN_PULL);
            file.put("seed", entry.saved().seed());
            file.put("format", format.extension());
            file.put("dataVersion", dataVersion);
            file.put("rootDepth", rootDepth);
            file.put("width", saved.width());
            file.put("height", saved.height());
            file.put("depth", saved.length());
            file.putArray("pasteOffset").add(saved.pasteOffset()[0]).add(saved.pasteOffset()[1])
                    .add(saved.pasteOffset()[2]);
        }
        byte[] text = (MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root) + System.lineSeparator())
                .getBytes(StandardCharsets.UTF_8);
        for (int number = 1; ; number++) {
            Path manifest = folder.resolve(species + "_manifest" + (number == 1 ? "" : number) + ".json");
            try {
                Files.write(manifest, text, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return;
            } catch (FileAlreadyExistsException e) {
                // An earlier library's manifest; try the next number.
            }
        }
    }

    /**
     * One wind level of a library.
     *
     * @param name     Name used in file names and the manifest.
     * @param strength Wind strength, as {@link Environment.Wind#strength()}.
     */
    public record WindLevel(String name, double strength) {
    }

    /**
     * One file of the library.
     *
     * @param level Wind level it was grown at.
     * @param saved File written.
     */
    private record Entry(WindLevel level, BatchExporter.Saved saved) {
    }
}
