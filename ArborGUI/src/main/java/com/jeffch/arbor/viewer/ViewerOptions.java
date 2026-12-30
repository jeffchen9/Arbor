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

import java.nio.file.Path;

/**
 * Parsed viewer command line.
 *
 * @param preset            Preset file, or null to start with a new tree.
 * @param screenshot        File to save and exit, or null for an interactive window.
 * @param assets            Folder from --assets, or null if it was not given.
 * @param realisticLighting Whether to start with sun lighting and shadows instead of Minecraft shading.
 * @param views             Whether the screenshot shows front, side, three-quarter and top views in one image.
 * @param variations        How many seeds, from {@code seed} up, the screenshot shows side by side, or 0 for one tree.
 * @param highDetail        Whether a views, variations or closeup image is drawn at twice the width and height.
 * @param closeup           The part of the tree a closeup shows, as {bottom, top, left, right} fractions of the tree
 *                          in that view, or null for no closeup.
 * @param view              Which of the {@link #VIEWS} a closeup looks from.
 * @param wireframe         Whether a screenshot shows only the branch skeleton's lines instead of blocks.
 * @param compare           Other designs drawn after this one, side by side from the front on the same seed and
 *                          labelled with their names, or empty for none.
 * @param leafView          How a screenshot's leaf density cloud shows the leaves of {@code leafLevels}, or null to
 *                          leave the cloud out.
 * @param leafLevels        Branch levels, by name, whose leaves the cloud brings out and whose branches the wireframe
 *                          outlines, or empty for none.
 * @param leafThreshold     Density below which the leaf cloud shows nothing, or null for the editor's default.
 * @param leafOpacity       How opaque the leaf cloud is, or null for the editor's default.
 * @param environment       Value of each environment option given, such as --wind, by option; the rest stay calm.
 * @param scene             Whether to show a forest scene of the design instead of the single tree.
 * @param sceneSettings     Value of each forest scene option given, such as --scene-density, by option; the rest
 *                          keep their defaults.
 * @param sceneSeed         Seed from --scene-seed, or null for the tree seed.
 * @param display           A flat, to-scale picture for publishing, or null for none.
 */
public record ViewerOptions(@Nullable Path preset, long seed, @Nullable Path screenshot, @Nullable Path assets,
                            boolean realisticLighting,
                            boolean views, int variations, boolean highDetail, double @Nullable [] closeup, int view,
                            boolean wireframe, java.util.List<Path> compare, ViewerState.@Nullable LeafView leafView,
                            java.util.List<String> leafLevels, @Nullable Double leafThreshold,
                            @Nullable Double leafOpacity,
                            java.util.Map<String, Double> environment, boolean scene,
                            java.util.Map<String, Double> sceneSettings, @Nullable Long sceneSeed,
                            @Nullable Display display) {
    public static final int DEFAULT_PIXELS_PER_BLOCK = 32;
    public static final int MIN_PIXELS_PER_BLOCK = 4;
    public static final int MAX_PIXELS_PER_BLOCK = 128;
    /**
     * The leaf cloud's threshold range, {low, high}, as the editor's Leaf density slider allows.
     */
    public static final double[] LEAF_THRESHOLD = {0, 0.95};
    /**
     * The leaf cloud's opacity range, {low, high}.
     */
    public static final double[] LEAF_OPACITY = {0.05, 6};
    public static final int MAX_VARIATIONS = 9;
    public static final java.util.List<String> VIEWS = java.util.List.of("front", "side", "three-quarter", "top");
    /**
     * The --leaf-view names, in {@link ViewerState.LeafView} order after normal, which is the editor's own and has no
     * option.
     */
    public static final java.util.List<String> LEAF_VIEWS = java.util.List.of("isolate", "dim", "colors");

    /**
     * A leaf cloud setting, refused with its name and range when it is out of range.
     *
     * @param name  The setting's name in the message.
     * @param value The value.
     * @param range {low, high}, both allowed.
     */
    public static double leafSetting(String name, double value, double[] range) {
        if (!(value >= range[0] && value <= range[1])) {
            throw new IllegalArgumentException(name + " must be a number from " + range[0] + " to " + range[1]);
        }
        return value;
    }

    /**
     * The leaf view a --leaf-view name stands for.
     *
     * @param name One of {@link #LEAF_VIEWS}.
     */
    public static ViewerState.LeafView leafView(String name) {
        if (!LEAF_VIEWS.contains(name)) {
            throw new IllegalArgumentException("leaf view must be one of " + LEAF_VIEWS + ", not \"" + name + "\"");
        }
        return ViewerState.LeafView.values()[LEAF_VIEWS.indexOf(name) + 1];
    }

    /**
     * Whether a leaf view only works with chosen levels: isolate and dim bring out some leaves against the rest.
     *
     * @param view The leaf view.
     */
    public static boolean needsLevels(ViewerState.LeafView view) {
        return view == ViewerState.LeafView.ISOLATE || view == ViewerState.LeafView.DIM;
    }

    /**
     * A flat, to-scale picture of the tree alone, with shadows and ambient occlusion.
     *
     * @param side           Whether it looks from the side rather than the front.
     * @param pixelsPerBlock Pixels along each block's edge.
     * @param transparent    Whether the background is left transparent.
     */
    public record Display(boolean side, int pixelsPerBlock, boolean transparent) {
    }
}
