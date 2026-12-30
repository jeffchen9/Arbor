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
import com.jeffch.arbor.viewer.PresetFiles;
import com.jeffch.arbor.viewer.ViewerOptions;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What the MCP server's tools do, without MCP. Every tool opens the preset file, works on it and saves it back, so
 * there is no state between calls. Problems come back as one-line {@link IllegalArgumentException}s. The SDK runs
 * calls in parallel, so the tools take turns: otherwise two edits to one file would each save over the other. Each
 * tool's work is in a class named for its job; this class runs one tool at a time and holds what they share.
 */
public final class ArborTools {
    static final ObjectMapper JSON = new ObjectMapper();
    /**
     * A tree from scratch: one plain trunk, for the assistant to add branches, leaves and blocks to.
     */
    private static final String SCRATCH = "{\"name\":\"new_tree\",\"tree\":{\"maxHeight\":32},\"levels\":[{\"name\":"
            + "\"trunk\",\"length\":{\"absolute\":12},\"radius\":{\"absolute\":1}}]}";

    private ArborTools() {
    }

    public static String bundledPresets() {
        return "Trees: " + String.join(", ", PresetFiles.TREE_TEMPLATES) + ". Bushes: "
                + String.join(", ", PresetFiles.BUSH_TEMPLATES) + ". Cacti: "
                + String.join(", ", PresetFiles.CACTUS_TEMPLATES);
    }

    /**
     * Starts a new preset file: a bare trunk to build on, or a copy of a bundled species.
     *
     * @param template Bundled preset name, or null to start from scratch.
     * @param file     New preset file; must not exist yet.
     */
    public static synchronized String newDesign(@Nullable String template, Path file) {
        Path target = file.toAbsolutePath();
        if (template != null && !PresetFiles.TEMPLATES.contains(template)) {
            throw new IllegalArgumentException("no bundled preset " + template + "; choose from " + bundledPresets());
        }
        if (Files.exists(target)) {
            throw new IllegalArgumentException(target + " already exists");
        }
        return guarded(() -> {
            String name = target.getFileName().toString().replaceFirst("(?i)\\.json$", "");
            PresetDocument document = template != null ? PresetFiles.fromTemplate(template)
                    : PresetDocument.create(SCRATCH, name);
            if (!document.saveAs(target)) {
                throw new IllegalArgumentException(target + ": " + document.error());
            }
            return "created " + target;
        });
    }

    /**
     * {@link SettingsGuide#describeSettings}, one call at a time.
     */
    public static synchronized String describeSettings(Path file, String section, String search) {
        return SettingsGuide.describeSettings(file, section, search);
    }

    /**
     * A preset file's JSON, or a bundled species' JSON when given its name, as an example to learn the format from.
     *
     * @param file Preset file, or a bundled species name.
     */
    public static synchronized String readDesign(Path file) {
        if (PresetFiles.TEMPLATES.contains(file.toString())) {
            return PresetFiles.templateText(file.toString());
        }
        return guarded(() -> {
            try {
                return Files.readString(open(file).file());
            } catch (IOException e) {
                throw new IllegalArgumentException(file.toAbsolutePath() + ": " + e.getMessage());
            }
        });
    }

    /**
     * {@link DesignEdits#setSetting}, one call at a time.
     */
    public static synchronized String setSetting(Path file, String path, String json, long seed) {
        return DesignEdits.setSetting(file, path, json, seed);
    }

    public static String setSetting(Path file, String path, String json) {
        return setSetting(file, path, json, 1);
    }

    /**
     * {@link DesignEdits#editDesign}, one call at a time.
     */
    public static synchronized String editDesign(Path file, String changes, long seed) {
        return DesignEdits.editDesign(file, changes, seed);
    }

    public static String editDesign(Path file, String changes) {
        return editDesign(file, changes, 1);
    }

    /**
     * {@link SettingsGuide#validate}, one call at a time.
     */
    public static synchronized String validate(Path file) {
        return SettingsGuide.validate(file);
    }

    /**
     * {@link TreeSummary#generate}, one call at a time.
     */
    public static synchronized String generate(Path file, long seed) {
        return TreeSummary.generate(file, seed);
    }

    /**
     * {@link TreeSummary#variationsSummary}, one call at a time.
     */
    public static synchronized String variationsSummary(Path file, long seed, long count) {
        return TreeSummary.variationsSummary(file, seed, count);
    }

    /**
     * {@link TreeExports#export}, one call at a time.
     */
    public static synchronized String export(Path file, long count, Path folder, String format,
                                             Map<String, Double> environment, long rootDepth) {
        return TreeExports.export(file, count, folder, format, environment, rootDepth);
    }

    /**
     * {@link TreeExports#exportLibrary}, one call at a time.
     */
    public static synchronized String exportLibrary(Path file, long variants, Path folder, String format, long rootDepth) {
        return TreeExports.exportLibrary(file, variants, folder, format, rootDepth);
    }

    /**
     * The tree's front, side, three-quarter and top views in one PNG. Rendering runs in a child Java process, so OpenGL
     * never runs on the server's thread and a graphics failure cannot take the server down.
     *
     * @param file       Preset file.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     */
    public static byte[] render(Path file, long seed, boolean highDetail, boolean wireframe) {
        return render(file, seed, highDetail, wireframe, List.of());
    }

    /**
     * {@link ToolRenderer#render}, one call at a time.
     */
    public static synchronized byte[] render(Path file, long seed, boolean highDetail, boolean wireframe, List<String> leaves) {
        return ToolRenderer.render(file, seed, highDetail, wireframe, leaves);
    }

    /**
     * One part of the tree up close, as a PNG.
     *
     * @param file       Tree design file.
     * @param view       One of {@link ViewerOptions#VIEWS}.
     * @param region     {bottom, top, left, right}, each a fraction of the tree from 0 to 1 as seen from that view.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     */
    public static byte[] renderCloseup(Path file, long seed, String view, double[] region, boolean highDetail,
                                       boolean wireframe) {
        return renderCloseup(file, seed, view, region, highDetail, wireframe, List.of());
    }

    /**
     * {@link ToolRenderer#renderCloseup}, one call at a time.
     */
    public static synchronized byte[] renderCloseup(Path file, long seed, String view, double[] region, boolean highDetail,
                                                    boolean wireframe, List<String> leaves) {
        return ToolRenderer.renderCloseup(file, seed, view, region, highDetail, wireframe, leaves);
    }

    /**
     * Trees from several seeds, side by side from the front at one scale, in one PNG.
     *
     * @param file       Preset file.
     * @param seed       First seed; the others follow it.
     * @param count      Number of trees, 2 to 9.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     */
    public static byte[] renderVariations(Path file, long seed, long count, boolean highDetail, boolean wireframe) {
        return renderVariations(file, seed, count, highDetail, wireframe, List.of());
    }

    /**
     * {@link ToolRenderer#renderVariations}, one call at a time.
     */
    public static synchronized byte[] renderVariations(Path file, long seed, long count, boolean highDetail,
                                                       boolean wireframe, List<String> leaves) {
        return ToolRenderer.renderVariations(file, seed, count, highDetail, wireframe, leaves);
    }

    /**
     * {@link EditHistory#undo}, one call at a time.
     */
    public static synchronized String undo(Path file, long steps) {
        return EditHistory.undo(file, steps);
    }

    /**
     * Renders the design with one setting at each of several values, without changing the file.
     *
     * @param file        Tree design file.
     * @param values      The values, as a JSON array of 2 to 9.
     * @param seed        Tree seed for every value.
     * @param highDetail  Whether to draw at twice the width and height.
     * @param wireframe   Whether to draw only the branch skeleton.
     * @param numbersOnly Whether to leave out the image, which then is null.
     */
    public static ToolRenderer.Comparison compare(Path file, String path, String values, long seed, boolean highDetail,
                                                  boolean wireframe, boolean numbersOnly) {
        return compare(file, path, values, seed, highDetail, wireframe, numbersOnly, List.of());
    }

    /**
     * {@link ToolRenderer#compare}, one call at a time.
     */
    public static synchronized ToolRenderer.Comparison compare(Path file, String path, String values, long seed,
                                                               boolean highDetail, boolean wireframe, boolean numbersOnly,
                                                               List<String> leaves) {
        return ToolRenderer.compare(file, path, values, seed, highDetail, wireframe, numbersOnly, leaves);
    }

    static ToolRenderer.Comparison compare(Path file, String path, String values, long seed, boolean highDetail,
                                           boolean wireframe) {
        return compare(file, path, values, seed, highDetail, wireframe, false);
    }

    static synchronized byte[] renderDisplay(Path file, Path saveTo, long seed, String view, long pixelsPerBlock,
                                             boolean transparent) {
        return ToolRenderer.renderDisplay(file, saveTo, seed, view, pixelsPerBlock, transparent);
    }

    public static synchronized String listBlocks(String filter) {
        return BlockLookup.listBlocks(filter);
    }

    public static String listBiomes(String filter) {
        String lower = filter.toLowerCase(java.util.Locale.ROOT);
        com.jeffch.arbor.viewer.minecraft.TintColors tints = new com.jeffch.arbor.viewer.minecraft.TintColors(null);
        String found = String.join("\n", com.jeffch.arbor.viewer.minecraft.Biomes.names().stream()
                .filter(name -> name.contains(lower))
                .map(name -> name + ": " + com.jeffch.arbor.viewer.minecraft.BlockColors.describeBiome(tints, name)).toList());
        return found.isEmpty() ? "No biome name contains \"" + filter + "\"." : found;
    }

    public static synchronized String blockColors(String filter) {
        return BlockLookup.blockColors(filter);
    }

    public static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalArgumentException(file + ": " + e.getMessage());
        }
    }

    public static PresetDocument open(Path file) {
        return PresetDocument.open(file.toAbsolutePath());
    }

    /**
     * Runs a tool, turning any failure, out of memory included, into one readable line.
     *
     * @param tool The tool's work.
     */
    public static String guarded(Supplier<String> tool) {
        try {
            return tool.get();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.getMessage() != null ? e.getMessage() : e.toString());
        } catch (OutOfMemoryError e) {
            throw new IllegalArgumentException("not enough memory; reduce counts, lengths or sizes");
        }
    }
}
