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

import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.viewer.ViewerApp;
import com.jeffch.arbor.viewer.ViewerOptions;
import com.jeffch.arbor.viewer.ViewerState;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The pictures of the render, render_closeup, render_variations and compare tools, drawn by the screenshot command in a
 * {@link RenderWorker}, and the leaf cloud and environment options they take.
 */
public final class ToolRenderer {
    private static final int RENDER_SECONDS = 60;

    private ToolRenderer() {
    }

    /**
     * The four views, with the leaf density cloud when {@code leaves} asks for it.
     *
     * @param file       Preset file.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     * @param leaves     Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                   or empty for none.
     */
    static byte[] render(Path file, long seed, boolean highDetail, boolean wireframe, List<String> leaves) {
        return screenshot(file, seed, highDetail, wireframe, leaves, "--views");
    }

    /**
     * The screenshot options that draw the leaf density cloud at its default threshold and opacity.
     *
     * @param file       Tree design file.
     * @param leafView   One of {@link ViewerOptions#LEAF_VIEWS}, or null for no cloud.
     * @param leafLevels Comma separated branch level names whose leaves to bring out, or null for none.
     */
    static List<String> leafOptions(Path file, @Nullable String leafView, @Nullable String leafLevels) {
        return leafOptions(file, leafView, leafLevels, null, null);
    }

    /**
     * The screenshot options that draw the leaf density cloud, checked against the design: empty without a leaf view.
     *
     * @param file       Tree design file.
     * @param leafView   One of {@link ViewerOptions#LEAF_VIEWS}, or null for no cloud.
     * @param leafLevels Comma separated branch level names whose leaves to bring out, or null for none.
     * @param threshold  Density below which the cloud shows nothing, or null for the default.
     * @param opacity    How opaque the cloud is, or null for the default.
     */
    static List<String> leafOptions(Path file, @Nullable String leafView, @Nullable String leafLevels, @Nullable Double threshold, @Nullable Double opacity) {
        if (leafView == null && (threshold != null || opacity != null)) {
            throw new IllegalArgumentException("leaf_threshold and leaf_opacity need leaf_view: isolate, dim or colors");
        }
        List<String> options = new ArrayList<>(levelOptions(file, leafView, leafLevels));
        if (threshold != null) {
            options.addAll(List.of("--leaf-threshold",
                    Double.toString(ViewerOptions.leafSetting("leaf_threshold", threshold, ViewerOptions.LEAF_THRESHOLD))));
        }
        if (opacity != null) {
            options.addAll(List.of("--leaf-opacity",
                    Double.toString(ViewerOptions.leafSetting("leaf_opacity", opacity, ViewerOptions.LEAF_OPACITY))));
        }
        return options;
    }

    /**
     * The screenshot options for wind, sun and slope around the tree, each checked against its range: empty when none
     * is given. They change only the picture, never the design.
     *
     * @param byParameter Value of each environment parameter given, such as wind_strength, by parameter name.
     */
    static List<String> environmentOptions(Map<String, Double> byParameter) {
        List<String> options = new ArrayList<>();
        for (ViewerState.Setting setting : ViewerState.ENVIRONMENT) {
            Double value = byParameter.get(setting.parameter());
            if (value != null) {
                options.addAll(List.of(setting.option(), Double.toString(setting.check(setting.parameter(), value))));
            }
        }
        return options;
    }

    /**
     * The --leaf-view and --leaf-levels options, checked against the design: empty without a leaf view.
     *
     * @param file       Tree design file.
     * @param leafView   One of {@link ViewerOptions#LEAF_VIEWS}, or null for no cloud.
     * @param leafLevels Comma separated branch level names whose leaves to bring out, or null for none.
     */
    private static List<String> levelOptions(Path file, @Nullable String leafView, @Nullable String leafLevels) {
        if (leafView == null) {
            if (leafLevels != null) {
                throw new IllegalArgumentException("leaf_levels needs leaf_view: isolate, dim or colors");
            }
            return List.of();
        }
        if (!ViewerOptions.LEAF_VIEWS.contains(leafView)) {
            throw new IllegalArgumentException("leaf_view must be one of " + ViewerOptions.LEAF_VIEWS);
        }
        if (leafLevels == null || leafLevels.isBlank()) {
            if (ViewerOptions.needsLevels(ViewerOptions.leafView(leafView))) {
                throw new IllegalArgumentException("leaf_view " + leafView + " needs leaf_levels, the branch levels whose "
                        + "leaves to bring out");
            }
            return List.of("--leaf-view", leafView);
        }
        List<String> names = Arrays.stream(leafLevels.split(",", -1)).map(String::strip).toList();
        if (names.contains("")) {
            throw new IllegalArgumentException("leaf_levels: a level name is blank");
        }
        String problem = ArborTools.guarded(() -> {
            String unknown = ViewerApp.unknownLevels(ArborTools.open(file).preset(), names);
            return unknown == null ? "" : unknown;
        });
        if (!problem.isEmpty()) {
            throw new IllegalArgumentException("leaf_levels: " + problem);
        }
        return List.of("--leaf-view", leafView, "--leaf-levels", String.join(",", names));
    }

    /**
     * One part of the tree up close, with the leaf density cloud when {@code leaves} asks for it.
     *
     * @param file       Tree design file.
     * @param view       One of {@link ViewerOptions#VIEWS}.
     * @param region     {bottom, top, left, right}, each a fraction of the tree from 0 to 1 as seen from that view.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     * @param leaves     Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                   or empty for none.
     */
    static byte[] renderCloseup(Path file, long seed, String view, double[] region, boolean highDetail,
                                boolean wireframe, List<String> leaves) {
        if (!ViewerOptions.VIEWS.contains(view)) {
            throw new IllegalArgumentException("view must be one of " + ViewerOptions.VIEWS);
        }
        for (double part : region) {
            if (!(part >= 0 && part <= 1)) {
                throw new IllegalArgumentException("bottom, top, left and right must each be from 0 to 1");
            }
        }
        if (region[0] >= region[1] || region[2] >= region[3]) {
            throw new IllegalArgumentException("bottom must be below top, and left before right");
        }
        return screenshot(file, seed, highDetail, wireframe, leaves, "--closeup", region[0] + "," + region[1] + "," + region[2] + ","
                + region[3], "--view", view);
    }

    /**
     * Trees from several seeds side by side, with the leaf density cloud when {@code leaves} asks for it.
     *
     * @param file       Preset file.
     * @param seed       First seed; the others follow it.
     * @param count      Number of trees, 2 to 9.
     * @param highDetail Whether to draw at twice the width and height, for about four times the pixels.
     * @param wireframe  Whether to draw only the branch skeleton's lines instead of blocks.
     * @param leaves     Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                   or empty for none.
     */
    static byte[] renderVariations(Path file, long seed, long count, boolean highDetail,
                                   boolean wireframe, List<String> leaves) {
        if (count < 2 || count > ViewerOptions.MAX_VARIATIONS) {
            throw new IllegalArgumentException("count must be 2 to " + ViewerOptions.MAX_VARIATIONS);
        }
        return screenshot(file, seed, highDetail, wireframe, leaves, "--variations", Long.toString(count));
    }

    /**
     * Runs the screenshot command in a render worker and returns the PNG it writes.
     *
     * @param file       Preset file.
     * @param highDetail Whether to add --high-detail.
     * @param wireframe  Whether to add --wireframe.
     * @param leaves     Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                   or empty for none.
     * @param extra      Screenshot options.
     */
    private static byte[] screenshot(Path file, long seed, boolean highDetail, boolean wireframe, List<String> leaves,
                                     String... extra) {
        return screenshot(null, file, seed, highDetail, wireframe, leaves, extra);
    }

    /**
     * The display picture of a tree, saved with its scale file beside it.
     *
     * @param file           Tree design file.
     * @param saveTo         PNG file to write.
     * @param seed           Tree seed.
     * @param view           front or side.
     * @param pixelsPerBlock Pixels along each block's edge.
     * @param transparent    Whether to leave the background transparent.
     */
    static byte[] renderDisplay(Path file, Path saveTo, long seed, String view, long pixelsPerBlock, boolean transparent) {
        List<String> extra = new ArrayList<>(List.of("--display", view, "--pixels-per-block", Long.toString(pixelsPerBlock)));
        if (transparent) {
            extra.add("--transparent");
        }
        return screenshot(saveTo, file, seed, false, false, List.of(), extra.toArray(String[]::new));
    }

    private static byte[] screenshot(@Nullable Path keep, Path file, long seed, boolean highDetail, boolean wireframe,
                                     List<String> leaves, String... extra) {
        String preset = ArborTools.guarded(() -> ArborTools.open(file).file().toAbsolutePath().toString());
        Path png = null;
        try {
            png = keep != null ? keep.toAbsolutePath() : Files.createTempFile("arbor-views", ".png");
            RenderWorker.Result result = RenderWorker.run(screenshotArguments(preset, seed, png.toString(), highDetail, wireframe,
                    leaves, extra), RENDER_SECONDS);
            if (result.code() != 0) {
                throw new IllegalArgumentException(result.error().isEmpty() ? "render failed" : result.error());
            }
            return Files.readAllBytes(png);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot render: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("render interrupted");
        } finally {
            if (keep == null && png != null) {
                try {
                    Files.deleteIfExists(png);
                } catch (IOException ignored) {
                    // A leftover temp file is harmless.
                }
            }
        }
    }

    /**
     * What follows the program name in the screenshot command.
     *
     * @param preset     Absolute path of the tree design.
     * @param png        File the screenshot is written to.
     * @param highDetail Whether to add --high-detail.
     * @param wireframe  Whether to add --wireframe.
     * @param leaves     Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                   or empty for none.
     * @param extra      Screenshot options.
     */
    static List<String> screenshotArguments(String preset, long seed, String png, boolean highDetail, boolean wireframe,
                                            List<String> leaves, String... extra) {
        List<String> arguments = new ArrayList<>(List.of("view", preset, "--seed", Long.toString(seed), "--screenshot", png));
        arguments.addAll(List.of(extra));
        arguments.addAll(leaves);
        if (highDetail) {
            arguments.add("--high-detail");
        }
        if (wireframe) {
            arguments.add("--wireframe");
        }
        return arguments;
    }

    /**
     * Renders the design with one setting at each of several values, with the leaf density cloud when {@code leaves}
     * asks for it.
     *
     * @param file        Tree design file.
     * @param values      The values, as a JSON array of 2 to 9.
     * @param seed        Tree seed for every value.
     * @param highDetail  Whether to draw at twice the width and height.
     * @param wireframe   Whether to draw only the branch skeleton.
     * @param numbersOnly Whether to leave out the image, which then is null.
     * @param leaves      Leaf view and environment options from {@link #leafOptions} and {@link #environmentOptions},
     *                    or empty for none.
     */
    static Comparison compare(Path file, String path, String values, long seed, boolean highDetail,
                              boolean wireframe, boolean numbersOnly, List<String> leaves) {
        JsonNode list;
        try {
            list = ArborTools.JSON.readTree(values);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("values: invalid JSON");
        }
        if (!list.isArray() || list.size() < 2 || list.size() > ViewerOptions.MAX_VARIATIONS) {
            throw new IllegalArgumentException("values must be a list of 2 to " + ViewerOptions.MAX_VARIATIONS + " values");
        }
        Path folder = null;
        try {
            folder = Files.createTempDirectory("arbor-compare");
            List<String> designs = new ArrayList<>();
            List<SpeciesPreset> presets = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            StringBuilder summary = new StringBuilder("Seed " + seed + (numbersOnly ? "."
                    : ", front view, one scale, left to right then down, each tile labelled with its value."));
            for (int i = 0; i < list.size(); i++) {
                String value = ArborTools.JSON.writeValueAsString(list.get(i));
                PresetDocument document = ArborTools.open(file);
                List<String> before = document.unknown();
                document.setJsonText(path, value);
                if (document.error() != null) {
                    throw new IllegalArgumentException("value " + (i + 1) + " (" + value + "): " + document.error());
                }
                DesignEdits.refuseNewUnknown(before, document);
                String label = path + " = " + value;
                // Tiles are narrow, so each is labelled with its value alone; the summary names the setting.
                document.setJsonText("name", ArborTools.JSON.writeValueAsString(value.length() > 24
                        ? value.substring(0, 23) + "…" : value));
                Path copy = folder.resolve(i + ".json");
                if (!document.saveAs(copy)) {
                    throw new IllegalArgumentException("cannot write a copy for value " + (i + 1));
                }
                designs.add(copy.toString());
                presets.add(document.preset());
                labels.add(label);
            }
            List<String> described = IntStream.range(0, labels.size()).parallel().mapToObj(i -> "\n" + labels.get(i) + ": "
                    + TreeSummary.describe(TreeGenerator.generate(presets.get(i), seed), presets.get(i))).toList();
            described.forEach(summary::append);
            byte[] png = numbersOnly ? null : screenshot(Path.of(designs.get(0)), seed, highDetail, wireframe, leaves,
                    "--compare",
                    String.join(java.io.File.pathSeparator, designs.subList(1, designs.size())));
            return new Comparison(png, summary.toString());
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot compare: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.getMessage() != null ? e.getMessage() : e.toString());
        } finally {
            if (folder != null) {
                try (var files = Files.list(folder)) {
                    for (Path copy : files.toList()) {
                        Files.deleteIfExists(copy);
                    }
                    Files.deleteIfExists(folder);
                } catch (IOException ignored) {
                    // A leftover temp file is harmless.
                }
            }
        }
    }

    /**
     * Images of one setting at several values, side by side from the front on one seed, with the numbers for each.
     *
     * @param png     The image.
     * @param summary The generate summary of each value.
     */
    record Comparison(byte[] png, String summary) {
    }
}
