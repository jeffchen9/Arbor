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
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;

/**
 * Parsed batch export command line. Seeds are always random, so there is deliberately no seed option.
 *
 * @param preset      Preset file to generate from.
 * @param count       Number of trees to export.
 * @param folder      Output folder, or null for the preset's default folder.
 * @param dataVersion Minecraft data version written into each file.
 * @param format      File format.
 * @param environment Wind and sun pull to grow the trees in; {@link Environment#NONE} keeps the preset's own.
 * @param rootDepth   Blocks the trunk continues below the paste point.
 */
public record ExportOptions(Path preset, int count, @Nullable Path folder, int dataVersion, ExportFormat format,
                            Environment environment, int rootDepth) {
    public static final String USAGE = "arbor export <design.json> --count <n> [--out <folder>] [--data-version <n>]"
            + " [--format schem|litematic|nbt] [--wind <0-0.3> [--wind-direction <degrees>] [--gust <0-1>]]"
            + " [--sun <0-5>] [--root-depth <0-" + BatchExporter.MAX_ROOT_DEPTH + ">]\n(schem is the default. Without"
            + " --wind the design's own wind is kept; --gust defaults to " + LibraryExporter.GUST + ". "
            + ExportFormat.NBT_LIMIT + ")";
    private static final int MAX_COUNT = 1_000_000;
    private static final double MAX_WIND = 0.3;
    private static final double MAX_SUN = 5;

    /**
     * Reads the arguments after {@code export}: one preset path plus the named options, in any order.
     *
     * @param args Command line arguments after {@code export}.
     * @throws IllegalArgumentException With the usage text, for anything missing or unknown, or one line naming the
     *                                  option whose value is out of range.
     */
    public static ExportOptions parse(String[] args) {
        Path preset = null;
        Path folder = null;
        ExportFormat format = ExportFormat.SCHEM;
        int count = 0;
        int dataVersion = SchemWriter.DEFAULT_DATA_VERSION;
        Double wind = null;
        Double degrees = null;
        Double gust = null;
        double sun = 1;
        int rootDepth = 0;
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--count" -> count = Integer.parseInt(value(args, ++i));
                    case "--out" -> folder = Path.of(value(args, ++i));
                    case "--data-version" -> dataVersion = Integer.parseInt(value(args, ++i));
                    case "--format" -> format = ExportFormat.parse(value(args, ++i));
                    case "--wind" -> wind = Double.parseDouble(value(args, ++i));
                    case "--wind-direction" -> degrees = Double.parseDouble(value(args, ++i));
                    case "--gust" -> gust = Double.parseDouble(value(args, ++i));
                    case "--sun" -> sun = Double.parseDouble(value(args, ++i));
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
        if (preset == null || count < 1 || count > MAX_COUNT || dataVersion < 1) {
            throw usage();
        }
        Environment.Wind blowing = null;
        if (wind != null) {
            check("--wind", wind, 0, MAX_WIND);
            check("--gust", gust == null ? LibraryExporter.GUST : gust, 0, 1);
            if (degrees != null && !Double.isFinite(degrees)) {
                throw new IllegalArgumentException("--wind-direction must be a number of degrees");
            }
            blowing = new Environment.Wind(degrees == null ? 0 : degrees, wind, gust == null ? LibraryExporter.GUST : gust);
        } else if (degrees != null || gust != null) {
            throw new IllegalArgumentException("--wind-direction and --gust need --wind");
        }
        check("--sun", sun, 0, MAX_SUN);
        checkRootDepth(rootDepth);
        Environment environment = blowing == null && sun == 1 ? Environment.NONE : new Environment(blowing, sun, null);
        return new ExportOptions(preset, count, folder, dataVersion, format, environment, rootDepth);
    }

    /**
     * Refuses a value outside a range, NaN included, with one line naming the option.
     *
     * @param option Option the value came from.
     * @param value  Value given.
     * @param min    Lowest allowed value.
     * @param max    Highest allowed value.
     */
    static void check(String option, double value, double min, double max) {
        if (!(value >= min && value <= max)) {
            throw new IllegalArgumentException(option + " must be from " + number(min) + " to " + number(max));
        }
    }

    /**
     * Refuses a root depth out of range, with one line naming the option.
     *
     * @param rootDepth Value of {@code --root-depth}.
     */
    static void checkRootDepth(int rootDepth) {
        check("--root-depth", rootDepth, 0, BatchExporter.MAX_ROOT_DEPTH);
    }

    /**
     * A limit as it reads best: without a fraction when it is whole.
     *
     * @param value Limit.
     */
    private static String number(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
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
