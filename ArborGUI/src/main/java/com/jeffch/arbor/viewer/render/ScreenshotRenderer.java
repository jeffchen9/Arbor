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

package com.jeffch.arbor.viewer.render;

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.PresetLoader;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.viewer.ViewerApp;
import com.jeffch.arbor.viewer.ViewerOptions;
import com.jeffch.arbor.viewer.ViewerState;
import com.jeffch.arbor.viewer.minecraft.MinecraftTextures;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.LongStream;

/**
 * The --screenshot images, drawn without a window: one view, the --views sheet, a --closeup, or several trees side by
 * side for --variations and --compare.
 */
public final class ScreenshotRenderer {
    public static final int DEFAULT_HEIGHT = 800;
    /**
     * The --views sheet: yaw and pitch of each view. Front and side at eye level match most photos; the side shows the
     * depth the front hides, and the top shows the crown's spread.
     */
    private static final List<float[]> SHEET_ANGLES = List.of(new float[]{0, 0}, new float[]{90, 0},
            new float[]{35, 18}, new float[]{0, OrbitCamera.MAX_PITCH});
    private static final List<String> SHEET_LABELS = List.of("Front", "Side", "Three-quarter", "Top");
    /**
     * Background kept around the tree when a sheet's tiles are cropped, in pixels.
     */
    private static final int CROP_MARGIN = 6;
    private static final int DISPLAY_MARGIN = 1;
    private static final int MAX_DISPLAY_SIDE = 8192;
    private static final int DEFAULT_WIDTH = 1280;
    private final ViewerOptions options;
    private final ViewerState state;
    private final OrbitCamera camera;
    private final ViewRenderer renderer;
    private final MinecraftTextures textures;

    /**
     * @param options  Command line options.
     * @param state    The view settings.
     * @param camera   The camera the renderer draws from.
     * @param renderer Draws the frames.
     * @param textures The Minecraft textures, when there are any.
     */
    public ScreenshotRenderer(ViewerOptions options, ViewerState state, OrbitCamera camera, ViewRenderer renderer,
                              MinecraftTextures textures) {
        this.options = options;
        this.state = state;
        this.camera = camera;
        this.renderer = renderer;
        this.textures = textures;
    }

    /**
     * Renders one frame at the default size and saves it.
     */
    public void renderScreenshot() {
        tintForDesign();
        if (options.display() != null) {
            renderDisplay();
            return;
        }
        if (options.variations() > 0 || !options.compare().isEmpty()) {
            renderVariations();
            return;
        }
        if (options.closeup() != null) {
            renderCloseup();
            return;
        }
        if (!options.views()) {
            Screenshot.write(options.screenshot(), keyed(renderer.capture(DEFAULT_WIDTH, DEFAULT_HEIGHT), true));
            return;
        }
        // Only the tree, framed once for every view so sizes compare across them: these are for matching a photo, where
        // the sun and wind markers and the ground would only hide and shrink it. Each tile is then cropped to the tree.
        state.showForces = false;
        state.showGround = false;
        renderer.frameTree();
        List<BufferedImage> tiles = new ArrayList<>();
        for (float[] angles : SHEET_ANGLES) {
            camera.turnTo(angles[0], angles[1]);
            tiles.add(renderer.capture(DEFAULT_WIDTH / sheetDivisor(), DEFAULT_HEIGHT / sheetDivisor()));
        }
        Screenshot.write(options.screenshot(), keyed(Screenshot.sheet(Screenshot.cropToContent(tiles, CROP_MARGIN),
                SHEET_LABELS), true));
    }

    /**
     * The first mesh is built before any design is known, so it is tinted as plains; this rebuilds it for the biome.
     */
    private void tintForDesign() {
        TexturedMesher mesher = textures.mesher();
        if (mesher == null || renderer.preset().tree().biome() == null) {
            return;
        }
        mesher.setBiome(renderer.preset().tree().biome());
        GeneratedTree tree = renderer.tree();
        renderer.uploadTree(ShapeMesher.mesh(tree.shapes()), mesher.mesh(tree.shapes(), tree.blocks()));
    }

    /**
     * The tree alone, seen level and without perspective at a whole number of pixels per block, with a block of margin
     * around it, and beside it a JSON file giving the scale and where the trunk stands in the picture.
     */
    private void renderDisplay() {
        ViewerOptions.Display display = options.display();
        GeneratedTree tree = renderer.tree();
        if (tree.shapes().isEmpty()) {
            throw new IllegalStateException("the tree has no blocks to show");
        }
        state.showForces = false;
        state.showGround = false;
        state.transparentBackground = display.transparent();
        int[] low = tree.shapes().min();
        int[] high = tree.shapes().max();
        int across = display.side() ? 2 : 0;
        int columns = high[across] + 1 - low[across] + 2 * DISPLAY_MARGIN;
        int rows = high[1] + 1 - low[1] + 2 * DISPLAY_MARGIN;
        int scale = display.pixelsPerBlock();
        int width = columns * scale;
        int height = rows * scale;
        if (Math.max(width, height) > MAX_DISPLAY_SIDE) {
            throw new IllegalStateException("the picture would be " + width + " by " + height + " pixels, over "
                    + MAX_DISPLAY_SIDE + "; use at most " + MAX_DISPLAY_SIDE / Math.max(columns, rows)
                    + " pixels per block");
        }
        camera.flat(new Vector3f(low[0] + high[0] + 1, low[1] + high[1] + 1, low[2] + high[2] + 1).mul(0.5f),
                rows / 2f, display.side() ? 90 : 0);
        renderer.lightFrom(SunLight.raking(camera.yaw()));
        Screenshot.write(options.screenshot(), renderer.capture(width, height));
        // Where the trunks leave the ground: the middle of their first nodes.
        double trunkX = 0;
        double trunkZ = 0;
        int trunks = 0;
        for (Branch branch : tree.skeleton().branches()) {
            if (branch.level() == 0) {
                trunkX += branch.nodes().get(0).position().x();
                trunkZ += branch.nodes().get(0).position().z();
                trunks++;
            }
        }
        double foot = trunks == 0 ? 0.5 : (display.side() ? trunkZ : trunkX) / trunks;
        // Seen from the side, +z runs to the left.
        double fromLeft = display.side() ? high[2] + 1 - foot : foot - low[0];
        String info = String.format(Locale.ROOT, "{\"pixelsPerBlock\":%d,\"view\":\"%s\",\"seed\":%d,\"imageWidth\":%d,"
                        + "\"imageHeight\":%d,\"treeWidthBlocks\":%d,\"treeHeightBlocks\":%d,\"trunkBaseX\":%d,\"trunkBaseY\":%d}",
                scale, display.side() ? "side" : "front", options.seed(), width, height,
                columns - 2 * DISPLAY_MARGIN, high[1] + 1, Math.round((fromLeft + DISPLAY_MARGIN) * scale),
                (high[1] + 1 + DISPLAY_MARGIN) * (long) scale);
        Path file = options.screenshot().toAbsolutePath();
        String name = file.getFileName().toString().replaceFirst("(?i)\\.png$", "");
        try {
            Files.writeString(file.resolveSibling(name + ".json"), info);
        } catch (IOException e) {
            throw new IllegalStateException("cannot write the scale file: " + e.getMessage());
        }
    }

    /**
     * One part of the tree, filling the image: the --closeup fractions pick a window of the tree as seen from the
     * chosen view, bottom to top and left to right. In the top view, bottom to top runs from the near side to the far
     * side.
     */
    private void renderCloseup() {
        state.showForces = false;
        state.showGround = false;
        GeneratedTree tree = renderer.tree();
        float[] angles = SHEET_ANGLES.get(options.view());
        double yaw = Math.toRadians(angles[0]);
        boolean top = options.view() == ViewerOptions.VIEWS.indexOf("top");
        Vector3f right = new Vector3f((float) Math.cos(yaw), 0, (float) -Math.sin(yaw));
        Vector3f up = top ? new Vector3f((float) -Math.sin(yaw), 0, (float) -Math.cos(yaw)) : new Vector3f(0, 1, 0);
        // The blocks alone, so the fractions match what render's views show; the full bounds also hold invisible leaf
        // density and skeleton.
        Bounds bounds = Bounds.of(tree);
        if (!tree.shapes().isEmpty()) {
            int[] low = tree.shapes().min();
            int[] high = tree.shapes().max();
            bounds.min.set(low[0], low[1], low[2]);
            bounds.max.set(high[0] + 1, high[1] + 1, high[2] + 1);
        }
        Vector3f center = new Vector3f(bounds.min).add(bounds.max).mul(0.5f);
        float rightLow = Float.MAX_VALUE;
        float rightHigh = -Float.MAX_VALUE;
        float upLow = Float.MAX_VALUE;
        float upHigh = -Float.MAX_VALUE;
        for (int corner = 0; corner < 8; corner++) {
            Vector3f point = new Vector3f((corner & 1) == 0 ? bounds.min.x : bounds.max.x,
                    (corner & 2) == 0 ? bounds.min.y : bounds.max.y, (corner & 4) == 0 ? bounds.min.z : bounds.max.z)
                    .sub(center);
            rightLow = Math.min(rightLow, point.dot(right));
            rightHigh = Math.max(rightHigh, point.dot(right));
            upLow = Math.min(upLow, point.dot(up));
            upHigh = Math.max(upHigh, point.dot(up));
        }
        double[] region = options.closeup();
        float halfWidth = (float) (region[3] - region[2]) * (rightHigh - rightLow) / 2;
        float halfHeight = (float) (region[1] - region[0]) * (upHigh - upLow) / 2;
        Vector3f focus = new Vector3f(center)
                .add(new Vector3f(right).mul(rightLow + (float) (region[2] + region[3]) / 2 * (rightHigh - rightLow)))
                .add(new Vector3f(up).mul(upLow + (float) (region[0] + region[1]) / 2 * (upHigh - upLow)));
        // frame() only uses the box's center and diagonal, so a flat box facing any way frames the window.
        camera.frame(new Vector3f(focus).sub(halfWidth, halfHeight, 0), new Vector3f(focus).add(halfWidth, halfHeight, 0));
        camera.turnTo(angles[0], angles[1]);
        BufferedImage image = renderer.capture(DEFAULT_WIDTH / sheetDivisor(), DEFAULT_HEIGHT / sheetDivisor());
        Screenshot.write(options.screenshot(), keyed(Screenshot.cropToContent(List.of(image), CROP_MARGIN).get(0), true));
    }

    /**
     * A wireframe screenshot with a key under it: each branch level's color and name, and with {@code counts} how many
     * branches of that level the tree has. Any other screenshot is returned as it is.
     *
     * @param image  The finished image.
     * @param counts Whether to add branch counts; a sheet of several trees has no single count.
     */
    private BufferedImage keyed(BufferedImage image, boolean counts) {
        if (!options.wireframe()) {
            return image;
        }
        SpeciesPreset preset = renderer.preset();
        GeneratedTree tree = renderer.tree();
        List<Screenshot.Key> keys = new ArrayList<>();
        for (int i = 0; i < preset.levels().size(); i++) {
            int level = i;
            long branches = tree.skeleton().branches().stream().filter(branch -> branch.level() == level).count();
            keys.add(new Screenshot.Key(preset.levels().get(i).name() + (counts ? ": " + branches : ""),
                    ViewRenderer.LEVEL_COLORS[i % ViewRenderer.LEVEL_COLORS.length]));
        }
        return Screenshot.withKey(image, keys);
    }

    /**
     * How much smaller than a full screenshot each sheet tile is drawn: half size normally, full size with
     * --high-detail, for about four times the pixels when a half-size tree is too small to read.
     */
    private int sheetDivisor() {
        return options.highDetail() ? 1 : 2;
    }

    /**
     * Several trees side by side from the front, framed once around all of them so their sizes compare too: the same
     * preset on several seeds, which shows how much the trees differ, or the --compare designs on one seed, which shows
     * what a setting does.
     */
    private void renderVariations() {
        GeneratedTree tree = renderer.tree();
        SpeciesPreset preset = renderer.preset();
        List<GeneratedTree> trees = new ArrayList<>(List.of(tree));
        List<SpeciesPreset> designs = new ArrayList<>(List.of(preset));
        List<String> labels = new ArrayList<>(List.of(options.compare().isEmpty() ? "Seed " + tree.seed() : preset.name()));
        trees.addAll(LongStream.range(1, Math.max(1, options.variations())).parallel()
                .mapToObj(i -> TreeGenerator.generate(preset, options.seed() + i)).toList());
        for (int i = 1; i < options.variations(); i++) {
            designs.add(preset);
            labels.add("Seed " + (options.seed() + i));
        }
        List<SpeciesPreset> others = options.compare().stream()
                .map(other -> ViewerApp.environment(options).applyTo(PresetLoader.load(other))).toList();
        trees.addAll(others.parallelStream().map(design -> TreeGenerator.generate(design, options.seed())).toList());
        designs.addAll(others);
        others.forEach(design -> labels.add(design.name()));
        Bounds all = Bounds.of(trees.get(0));
        for (GeneratedTree other : trees) {
            Bounds bounds = Bounds.of(other);
            all.include(bounds.min.x, bounds.min.y, bounds.min.z);
            all.include(bounds.max.x, bounds.max.y, bounds.max.z);
        }
        state.showForces = false;
        state.showGround = false;
        camera.frame(all.min, all.max);
        camera.turnTo(0, 0);
        TexturedMesher texturedMesher = textures.mesher();
        List<BufferedImage> tiles = new ArrayList<>();
        for (int i = 0; i < trees.size(); i++) {
            GeneratedTree shown = trees.get(i);
            renderer.setTree(shown);
            // Each design's own leaves: its leaf tints and which of them grow on the --leaf-levels.
            SpeciesPreset design = designs.get(i);
            renderer.setPreset(design);
            if (texturedMesher != null) {
                texturedMesher.setBiome(design.tree().biome());
            }
            if (options.leafView() != null) {
                renderer.showLeaves(ViewerApp.leafMask(design, options.leafLevels()));
            }
            renderer.uploadTree(ShapeMesher.mesh(shown.shapes()),
                    texturedMesher == null ? null : texturedMesher.mesh(shown.shapes(), shown.blocks()));
            renderer.lightingChanged();
            tiles.add(renderer.capture(DEFAULT_WIDTH / sheetDivisor(), DEFAULT_HEIGHT / sheetDivisor()));
        }
        renderer.setPreset(preset);
        Screenshot.write(options.screenshot(), keyed(Screenshot.sheet(Screenshot.cropToContent(tiles, CROP_MARGIN), labels),
                false));
    }
}
