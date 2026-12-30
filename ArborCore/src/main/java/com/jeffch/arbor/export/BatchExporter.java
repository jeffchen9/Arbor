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

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.preset.PresetException;
import com.jeffch.arbor.preset.SpeciesPreset;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.LongStream;

/**
 * Generates trees from random seeds, on all CPU cores, and saves each as a new file in an {@link ExportFormat}.
 * Exported trees always grow on flat ground, because a file is pasted later onto whatever ground is there.
 */
public final class BatchExporter {
    /**
     * The most blocks the trunk can be continued below the paste point.
     */
    public static final int MAX_ROOT_DEPTH = 8;
    private static final int NUMBER_DIGITS = 4;

    private BatchExporter() {
    }

    /**
     * Where a preset's trees go unless told otherwise.
     *
     * @param preset Preset being exported.
     */
    public static Path defaultFolder(SpeciesPreset preset) {
        return Path.of("exports", defaultName(preset));
    }

    /**
     * Exports up to {@code count} trees and returns how many were written. Existing files are never replaced.
     *
     * @param preset      Preset to export.
     * @param count       Number of trees wanted.
     * @param folder      Folder to write into.
     * @param dataVersion Minecraft data version written into each file.
     * @param progress    Receives the number of trees finished so far; may be called from several threads.
     * @param cancelled   Checked before each tree; when true, no further trees are started.
     */
    public static int export(SpeciesPreset preset, int count, Path folder, int dataVersion, IntConsumer progress,
                             BooleanSupplier cancelled) throws IOException {
        return export(preset, count, folder, defaultName(preset), dataVersion, progress, cancelled);
    }

    /**
     * Like {@link #export(SpeciesPreset, int, Path, String, int, ExportFormat, IntConsumer, BooleanSupplier)}, writing
     * {@code .schem} files.
     */
    public static int export(SpeciesPreset preset, int count, Path folder, String fileName, int dataVersion,
                             IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        return export(preset, count, folder, fileName, dataVersion, ExportFormat.SCHEM, progress, cancelled);
    }

    /**
     * Exports as {@code name_0001.schem} and so on, with the format's extension, skipping numbers already used in the
     * folder. The trees grow on flat ground in no environment: see
     * {@link #export(SpeciesPreset, int, Path, String, int, ExportFormat, Environment, int, IntConsumer,
     * BooleanSupplier)}.
     *
     * @param preset      Preset to export.
     * @param count       Number of trees wanted.
     * @param folder      Folder to write into.
     * @param fileName    Base file name, cleaned with {@link #safeFileName}; it must not clean to nothing.
     * @param dataVersion Minecraft data version written into each file.
     * @param format      File format.
     * @param progress    Receives the number of trees finished so far; may be called from several threads.
     * @param cancelled   Checked before each tree; when true, no further trees are started.
     */
    public static int export(SpeciesPreset preset, int count, Path folder, String fileName, int dataVersion,
                             ExportFormat format, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        return export(preset, count, folder, fileName, dataVersion, format, Environment.NONE, 0, progress, cancelled);
    }

    /**
     * Exports as {@code name_0001.schem} and so on, with the format's extension, skipping numbers already used in the
     * folder. A file is pasted later on whatever ground is there, so every tree grows on flat ground: the environment's
     * ground is ignored, and so is the preset's own {@code groundNormal}. Only the environment's wind and sun pull are
     * used.
     *
     * @param preset      Preset to export.
     * @param count       Number of trees wanted.
     * @param folder      Folder to write into.
     * @param fileName    Base file name, cleaned with {@link #safeFileName}; it must not clean to nothing.
     * @param dataVersion Minecraft data version written into each file.
     * @param format      File format.
     * @param environment Wind and sun pull to grow the trees in; {@link Environment#NONE} keeps the preset's own.
     * @param rootDepth   Blocks the trunk's bottom layer continues below the paste point, from 0 to
     *                    {@value #MAX_ROOT_DEPTH}, so a tree can sink into uneven ground.
     * @param progress    Receives the number of trees finished so far; may be called from several threads.
     * @param cancelled   Checked before each tree; when true, no further trees are started.
     */
    public static int export(SpeciesPreset preset, int count, Path folder, String fileName, int dataVersion,
                             ExportFormat format, Environment environment, int rootDepth, IntConsumer progress,
                             BooleanSupplier cancelled) throws IOException {
        String name = safeFileName(fileName);
        if (name.isEmpty()) {
            throw new IllegalArgumentException("export name is empty");
        }
        checkRootDepth(rootDepth);
        checkPicked(preset);
        Files.createDirectories(folder);
        return write(preset, randomSeeds(count), folder, name, NUMBER_DIGITS, dataVersion, format, environment, rootDepth,
                progress, cancelled, saved -> {
                });
    }

    /**
     * Refuses a root depth out of range.
     *
     * @param rootDepth Blocks the trunk continues below the paste point.
     */
    static void checkRootDepth(int rootDepth) {
        if (rootDepth < 0 || rootDepth > MAX_ROOT_DEPTH) {
            throw new IllegalArgumentException("root depth must be from 0 to " + MAX_ROOT_DEPTH);
        }
    }

    /**
     * Refuses a Conquest Reforged tree whose wood or leaves are not picked yet, which has no blocks to write.
     */
    static void checkPicked(SpeciesPreset preset) {
        preset.unpicked().ifPresent(message -> {
            throw new PresetException(message);
        });
    }

    /**
     * Distinct random seeds, so no two files hold the same tree.
     *
     * @param count Number of seeds.
     */
    static long[] randomSeeds(int count) {
        Set<Long> seeds = new LinkedHashSet<>();
        while (seeds.size() < count) {
            seeds.add(ThreadLocalRandom.current().nextLong(Long.MAX_VALUE));
        }
        return seeds.stream().mapToLong(Long::longValue).toArray();
    }

    /**
     * One tree as it is exported: grown in the environment's wind and sun, always on flat ground.
     *
     * @param preset      Preset to grow.
     * @param environment Wind and sun pull; its ground is ignored.
     */
    static GeneratedTree generate(SpeciesPreset preset, long seed, Environment environment) {
        return TreeGenerator.generate(preset, seed,
                new Environment(environment.wind(), environment.sunPull(), GroundPlane.FLAT));
    }

    /**
     * Generates and saves a tree for each seed, on all cores, and returns how many were written.
     *
     * @param preset      Preset to export.
     * @param seeds       One seed per tree.
     * @param folder      Existing folder to write into.
     * @param name        Clean file name before the number.
     * @param digits      Digits the number is padded to.
     * @param dataVersion Minecraft data version written into each file.
     * @param format      File format.
     * @param environment Wind and sun pull; its ground is ignored.
     * @param rootDepth   Blocks the trunk continues below the paste point.
     * @param progress    Receives the number of trees finished so far; may be called from several threads.
     * @param cancelled   Checked before each tree; when true, no further trees are started.
     * @param saved       Receives each file written; may be called from several threads.
     */
    static int write(SpeciesPreset preset, long[] seeds, Path folder, String name, int digits, int dataVersion,
                     ExportFormat format, Environment environment, int rootDepth, IntConsumer progress,
                     BooleanSupplier cancelled, Consumer<Saved> saved) throws IOException {
        AtomicInteger number = new AtomicInteger();
        AtomicInteger written = new AtomicInteger();
        AtomicBoolean failed = new AtomicBoolean();
        try {
            // Each seed is generated and saved on whichever core is free. After a failure or a cancel, the trees still
            // queued are skipped, while ones already running finish normally.
            LongStream.of(seeds).parallel().forEach(seed -> {
                if (failed.get() || cancelled.getAsBoolean()) {
                    return;
                }
                try {
                    BlockBox box = new BlockBox(generate(preset, seed, environment), rootDepth);
                    saved.accept(new Saved(save(box, name, digits, folder, number,
                            SchemWriter.dataVersion(preset, dataVersion), format), seed, box));
                    progress.accept(written.incrementAndGet());
                } catch (IOException e) {
                    failed.set(true);
                    throw new UncheckedIOException(e);
                } catch (RuntimeException e) {
                    failed.set(true);
                    throw e;
                }
            });
        } catch (UncheckedIOException e) {
            // A stream cannot throw checked exceptions, so the file error was wrapped above; hand back the original.
            throw e.getCause();
        }
        return written.get();
    }

    /**
     * Writes one tree under the next free number and returns its file. Creating the file only when it does not exist yet
     * means two threads, or a file left by an earlier export, can never be overwritten. A half-written file is deleted on
     * failure.
     *
     * @param box         Blocks to write.
     * @param name        File name before the number.
     * @param digits      Digits the number is padded to.
     * @param folder      Folder to write into.
     * @param number      Next number to try, shared between threads.
     * @param dataVersion Minecraft data version written into the file.
     * @param format      File format.
     */
    private static Path save(BlockBox box, String name, int digits, Path folder, AtomicInteger number,
                             int dataVersion, ExportFormat format) throws IOException {
        while (true) {
            String label = String.format(Locale.ROOT, "%s_%0" + digits + "d", name, number.incrementAndGet());
            Path file = folder.resolve(label + "." + format.extension());
            OutputStream raw;
            try {
                raw = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            } catch (FileAlreadyExistsException e) {
                // That number is taken; try the next one.
                continue;
            }
            try (OutputStream out = new BufferedOutputStream(raw)) {
                format.write(out, box, label, dataVersion);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(file);
                throw e;
            }
            return file;
        }
    }

    /**
     * Where a folder dialog opens for typed text: that path, or the working folder when it is blank or invalid.
     *
     * @param typed Folder path as typed.
     */
    public static Path browseStart(String typed) {
        try {
            return Path.of(typed.isBlank() ? "." : typed.trim()).toAbsolutePath();
        } catch (InvalidPathException e) {
            return Path.of(".").toAbsolutePath();
        }
    }

    /**
     * The file name a preset's trees use unless told otherwise.
     *
     * @param preset Preset being exported.
     */
    public static String defaultName(SpeciesPreset preset) {
        String cleaned = safeFileName(preset.name());
        return cleaned.isEmpty() ? "tree" : cleaned;
    }

    /**
     * A name that is safe in any folder: other characters become underscores and edge dots and underscores go.
     * The result is empty when nothing usable remains.
     *
     * @param name Name to clean up.
     */
    public static String safeFileName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("^[._]+|[._]+$", "");
    }

    /**
     * One file an export wrote. It keeps only numbers, not the tree, so a long export does not hold every tree in memory.
     *
     * @param file        File written.
     * @param seed        Seed of the tree in it.
     * @param width       Size along x, in blocks.
     * @param height      Size along y, in blocks.
     * @param length      Size along z, in blocks.
     * @param pasteOffset The paste point measured from the file's lowest corner.
     */
    record Saved(Path file, long seed, int width, int height, int length, int[] pasteOffset) {
        /**
         * The numbers of a box that was written.
         *
         * @param file File written.
         * @param seed Seed of the tree in it.
         * @param box  Blocks written.
         */
        Saved(Path file, long seed, BlockBox box) {
            this(file, seed, box.width, box.height, box.length, new int[]{-box.offset[0], -box.offset[1], -box.offset[2]});
        }
    }
}
