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

package com.jeffch.arbor.viewer;

import org.jspecify.annotations.Nullable;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Reads the editor's command line.
 */
public final class ViewerCli {
    public static final String USAGE =
            "usage: arbor [view] [<design.json>] [--seed <n>] [--assets <folder>] [--lighting minecraft|realistic] [--display front|side [--pixels-per-block <n>] [--transparent]] [<environment>] [--scene [<scene>]] | "
                    + "arbor view <design.json> --screenshot <file.png> [--views | --variations <2-9> | --compare <other.json>[" + java.io.File.pathSeparator + "<other.json>...] | --closeup <bottom,top,left,right> [--view front|side|three-quarter|top]] [--high-detail] [--wireframe] [--seed <n>] [--assets <folder>] "
                    + "[--leaf-view isolate|dim|colors [--leaf-levels <level>[,<level>...]] [--leaf-threshold <0-0.95>] [--leaf-opacity <0.05-6>]] [--lighting minecraft|realistic] [--display front|side [--pixels-per-block <n>] [--transparent]] [<environment>] | "
                    + "arbor view <design.json> --screenshot <file.png> --scene [<scene>] [--wireframe] [--seed <n>] [--assets <folder>] [--lighting minecraft|realistic] [--display front|side [--pixels-per-block <n>] [--transparent]] [<environment>] | "
                    + com.jeffch.arbor.export.ExportOptions.USAGE + " | " + com.jeffch.arbor.export.LibraryOptions.USAGE
                    + " | arbor mcp; <environment> is any of "
                    + ViewerState.ENVIRONMENT.stream().map(setting -> "[" + setting.option() + " <" + number(setting.min())
                    + "-" + number(setting.max()) + ">]").collect(java.util.stream.Collectors.joining(" "))
                    + "; <scene> is any of " + ViewerState.SCENE.stream().map(setting -> "[" + setting.option() + " <"
                    + number(setting.min()) + "-" + number(setting.max()) + ">]").collect(java.util.stream.Collectors.joining(" "))
                    + " [--scene-seed <n>]";

    private ViewerCli() {
    }

    /**
     * Reads an optional preset path plus the named options, in any order. A screenshot needs a preset.
     *
     * @param args Command line arguments.
     */
    public static ViewerOptions parse(String[] args) {
        Arguments arguments = new Arguments();
        arguments.read(args);
        arguments.checkCombinations();
        ViewerOptions.Display shown = arguments.displayImage();
        return arguments.options(shown);
    }

    /**
     * The options as typed, before they are checked against each other.
     */
    private static final class Arguments {
        @Nullable Path preset;
        @Nullable Path screenshot;
        @Nullable Path assets;
        long seed = 1;
        boolean realistic;
        boolean views;
        int variations;
        boolean highDetail;
        double @Nullable [] closeup;
        @Nullable String view;
        boolean wireframe;
        java.util.List<Path> compare = java.util.List.of();
        ViewerState.@Nullable LeafView leafView;
        java.util.List<String> leafLevels = java.util.List.of();
        @Nullable Double leafThreshold;
        @Nullable Double leafOpacity;
        java.util.Map<String, Double> environment = new java.util.HashMap<>();
        boolean scene;
        java.util.Map<String, Double> sceneSettings = new java.util.HashMap<>();
        @Nullable Long sceneSeed;
        @Nullable String display;
        @Nullable Integer pixelsPerBlock;
        boolean transparent;

        /** Takes each argument in turn. */
        void read(String[] args) {
            try {
                for (int i = 0; i < args.length; i++) {
                    String option = args[i];
                    ViewerState.Setting setting = ViewerState.ENVIRONMENT.stream()
                            .filter(candidate -> candidate.option().equals(option)).findFirst().orElse(null);
                    if (setting != null) {
                        environment.put(setting.option(), leafSetting(setting.option(), value(args, ++i),
                                new double[]{setting.min(), setting.max()}));
                        continue;
                    }
                    ViewerState.Setting sceneSetting = ViewerState.SCENE.stream()
                            .filter(candidate -> candidate.option().equals(option)).findFirst().orElse(null);
                    if (sceneSetting != null) {
                        sceneSettings.put(sceneSetting.option(), leafSetting(sceneSetting.option(), value(args, ++i),
                                new double[]{sceneSetting.min(), sceneSetting.max()}));
                        continue;
                    }
                    switch (args[i]) {
                        case "--seed" -> seed = Long.parseLong(value(args, ++i));
                        case "--screenshot" -> screenshot = Path.of(value(args, ++i));
                        case "--assets" -> assets = Path.of(value(args, ++i));
                        case "--views" -> views = true;
                        case "--variations" -> variations = Integer.parseInt(value(args, ++i));
                        case "--high-detail" -> highDetail = true;
                        case "--closeup" -> closeup = closeup(value(args, ++i));
                        case "--view" -> view = value(args, ++i);
                        case "--wireframe" -> wireframe = true;
                        case "--scene" -> scene = true;
                        case "--display" -> display = value(args, ++i);
                        case "--pixels-per-block" -> pixelsPerBlock = Integer.parseInt(value(args, ++i));
                        case "--transparent" -> transparent = true;
                        case "--scene-seed" -> sceneSeed = Long.parseLong(value(args, ++i));
                        case "--compare" ->
                                compare = java.util.Arrays.stream(value(args, ++i).split(java.util.regex.Pattern.quote(
                                        java.io.File.pathSeparator))).map(Path::of).toList();
                        case "--leaf-view" -> leafView = ViewerOptions.leafView(value(args, ++i));
                        case "--leaf-levels" -> leafLevels = levels(value(args, ++i));
                        case "--leaf-threshold" -> leafThreshold = leafSetting("--leaf-threshold", value(args, ++i),
                                ViewerOptions.LEAF_THRESHOLD);
                        case "--leaf-opacity" -> leafOpacity = leafSetting("--leaf-opacity", value(args, ++i),
                                ViewerOptions.LEAF_OPACITY);
                        case "--lighting" -> {
                            String lighting = value(args, ++i);
                            if (!lighting.equals("minecraft") && !lighting.equals("realistic")) {
                                throw new IllegalArgumentException(USAGE);
                            }
                            realistic = lighting.equals("realistic");
                        }
                        default -> {
                            if (args[i].startsWith("--") || preset != null) {
                                throw new IllegalArgumentException(USAGE);
                            }
                            preset = Path.of(args[i]);
                        }
                    }
                }
            } catch (NumberFormatException | InvalidPathException e) {
                throw new IllegalArgumentException(USAGE);
            }
        }

        /** Refuses options that need one another, or cannot be used together. */
        void checkCombinations() {
            boolean badVariations = variations != 0 && (screenshot == null || views || variations < 2
                    || variations > ViewerOptions.MAX_VARIATIONS);
            boolean badCompare = !compare.isEmpty() && (screenshot == null || views || variations != 0 || closeup != null
                    || compare.size() + 1 > ViewerOptions.MAX_VARIATIONS);
            boolean badDetail = highDetail && !views && variations == 0 && closeup == null && compare.isEmpty();
            boolean badCloseup = closeup != null && (screenshot == null || views || variations != 0)
                    || view != null && (closeup == null || !ViewerOptions.VIEWS.contains(view));
            if (screenshot != null && preset == null || views && screenshot == null || badVariations || badDetail
                    || badCloseup || badCompare || wireframe && screenshot == null
                    || (leafView != null || !leafLevels.isEmpty() || leafThreshold != null || leafOpacity != null)
                    && screenshot == null) {
                throw new IllegalArgumentException(USAGE);
            }
            if (leafView == null && (leafThreshold != null || leafOpacity != null)) {
                throw new IllegalArgumentException("--leaf-threshold and --leaf-opacity need --leaf-view. " + USAGE);
            }
            if (leafView == null && !leafLevels.isEmpty()) {
                throw new IllegalArgumentException("--leaf-levels needs --leaf-view. " + USAGE);
            }
            if (!scene && (!sceneSettings.isEmpty() || sceneSeed != null)) {
                throw new IllegalArgumentException("--scene-* options need --scene. " + USAGE);
            }
            if (scene && (views || variations != 0 || !compare.isEmpty() || closeup != null || leafView != null)) {
                throw new IllegalArgumentException("--scene cannot be used with --views, --variations, --compare, --closeup or "
                        + "--leaf-view. " + USAGE);
            }
            if (ViewerOptions.needsLevels(leafView) && leafLevels.isEmpty()) {
                throw new IllegalArgumentException("--leaf-view " + ViewerOptions.LEAF_VIEWS.get(leafView.ordinal() - 1)
                        + " needs --leaf-levels. " + USAGE);
            }
        }

        /** The --display request, or null. A display image is always lit realistically. */
        ViewerOptions.@Nullable Display displayImage() {
            ViewerOptions.Display shown = null;
            if (display != null) {
                int scale = pixelsPerBlock == null ? ViewerOptions.DEFAULT_PIXELS_PER_BLOCK : pixelsPerBlock;
                if (!display.equals("front") && !display.equals("side") || screenshot == null || views || variations != 0
                        || closeup != null || !compare.isEmpty() || wireframe || scene || leafView != null) {
                    throw new IllegalArgumentException("--display takes front or side, and needs --screenshot alone. " + USAGE);
                }
                if (scale < ViewerOptions.MIN_PIXELS_PER_BLOCK || scale > ViewerOptions.MAX_PIXELS_PER_BLOCK) {
                    throw new IllegalArgumentException("--pixels-per-block must be between " + ViewerOptions.MIN_PIXELS_PER_BLOCK
                            + " and " + ViewerOptions.MAX_PIXELS_PER_BLOCK);
                }
                shown = new ViewerOptions.Display(display.equals("side"), scale, transparent);
                realistic = true;
            } else if (pixelsPerBlock != null || transparent) {
                throw new IllegalArgumentException("--pixels-per-block and --transparent need --display. " + USAGE);
            }
            return shown;
        }

        /** The checked options. */
        ViewerOptions options(ViewerOptions.@Nullable Display shown) {
            return new ViewerOptions(preset, seed, screenshot, assets, realistic, views, variations, highDetail, closeup,
                    view == null ? 0 : ViewerOptions.VIEWS.indexOf(view), wireframe, compare, leafView, leafLevels,
                    leafThreshold, leafOpacity, java.util.Map.copyOf(environment), scene,
                    java.util.Map.copyOf(sceneSettings), sceneSeed, shown);
        }
    }

    /**
     * A range end as the usage shows it, without a needless ".0".
     *
     * @param value Range end.
     */
    private static String number(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    /**
     * A leaf cloud number, refused with the option's name and range when it is not a number in range.
     *
     * @param option The option.
     * @param text   Its value.
     * @param range  {low, high}, both allowed.
     */
    private static Double leafSetting(String option, String text, double[] range) {
        double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            value = Double.NaN;
        }
        try {
            return ViewerOptions.leafSetting(option, value, range);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage() + ". " + USAGE);
        }
    }

    /**
     * The level names of --leaf-levels, each trimmed; none may be blank.
     *
     * @param text Comma separated level names.
     */
    private static java.util.List<String> levels(String text) {
        java.util.List<String> names = java.util.Arrays.stream(text.split(",", -1)).map(String::strip).toList();
        if (names.contains("")) {
            throw new IllegalArgumentException("--leaf-levels: a level name is blank. " + USAGE);
        }
        return names;
    }

    /**
     * The four closeup fractions, each from 0 to 1, with bottom below top and left before right.
     *
     * @param text {@code bottom,top,left,right}.
     */
    private static double[] closeup(String text) {
        String[] parts = text.split(",", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException(USAGE);
        }
        double[] region = new double[4];
        for (int i = 0; i < 4; i++) {
            region[i] = Double.parseDouble(parts[i].trim());
            if (!(region[i] >= 0 && region[i] <= 1)) {
                throw new IllegalArgumentException(USAGE);
            }
        }
        if (region[0] >= region[1] || region[2] >= region[3]) {
            throw new IllegalArgumentException(USAGE);
        }
        return region;
    }

    /**
     * The value after an option, or a usage error when the option is last.
     *
     * @param args  Command line arguments.
     * @param index Position of the option.
     */
    private static String value(String[] args, int index) {
        if (index >= args.length) {
            throw new IllegalArgumentException(USAGE);
        }
        return args[index];
    }
}
