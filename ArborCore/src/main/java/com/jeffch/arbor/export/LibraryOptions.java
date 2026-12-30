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

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;

/**
 * Parsed library export command line: see {@link LibraryExporter}. Seeds are always random.
 *
 * @param preset      Preset file to generate from.
 * @param variants    Trees to export at each wind level.
 * @param folder      Output folder, or null for the preset's default folder.
 * @param dataVersion Minecraft data version written into each file.
 * @param format      File format.
 * @param rootDepth   Blocks the trunk continues below the paste point.
 */
public record LibraryOptions(Path preset, int variants, @Nullable Path folder, int dataVersion, ExportFormat format,
                             int rootDepth) {
    public static final int MAX_VARIANTS = 1000;
    public static final String USAGE = "arbor library <design.json> --variants <1-" + MAX_VARIANTS + ">"
            + " [--out <folder>] [--data-version <n>] [--format schem|litematic|nbt] [--root-depth <0-"
            + BatchExporter.MAX_ROOT_DEPTH + ">]";

    /**
     * Reads the arguments after {@code library}: one preset path plus the named options, in any order.
     *
     * @param args Command line arguments after {@code library}.
     * @throws IllegalArgumentException With the usage text, for anything missing or unknown, or one line naming the
     *                                  option whose value is out of range.
     */
    public static LibraryOptions parse(String[] args) {
        Path preset = null;
        Path folder = null;
        ExportFormat format = ExportFormat.SCHEM;
        Integer variants = null;
        int dataVersion = SchemWriter.DEFAULT_DATA_VERSION;
        int rootDepth = 0;
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--variants" -> variants = Integer.parseInt(value(args, ++i));
                    case "--out" -> folder = Path.of(value(args, ++i));
                    case "--data-version" -> dataVersion = Integer.parseInt(value(args, ++i));
                    case "--format" -> format = ExportFormat.parse(value(args, ++i));
                    case "--root-depth" -> rootDepth = Integer.parseInt(value(args, ++i));
                    default -> {
                        // Anything else is the preset path; an unknown option or a second path is an error.
                        if (args[i].startsWith("--") || preset != null) {
                            throw usage();
                        }
                        preset = Path.of(args[i]);
                    }
                }
            }
        } catch (IllegalArgumentException e) {
            // Bad numbers, paths and format names all get the usage text.
            throw usage();
        }
        if (preset == null || variants == null || dataVersion < 1) {
            throw usage();
        }
        ExportOptions.check("--variants", variants, 1, MAX_VARIANTS);
        ExportOptions.checkRootDepth(rootDepth);
        return new LibraryOptions(preset, variants, folder, dataVersion, format, rootDepth);
    }

    /**
     * The value that follows an option, or a usage error when the option is last.
     *
     * @param args  Command line arguments.
     * @param index Position of the option.
     */
    private static String value(String[] args, int index) {
        if (index >= args.length) {
            throw usage();
        }
        return args[index];
    }

    private static IllegalArgumentException usage() {
        return new IllegalArgumentException("usage: " + USAGE);
    }
}
