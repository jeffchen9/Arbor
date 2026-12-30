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

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.preset.*;
import com.jeffch.arbor.scene.Scene;
import com.jeffch.arbor.shape.ShapeClass;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.viewer.*;
import com.jeffch.arbor.viewer.minecraft.MinecraftTextures;
import com.jeffch.arbor.viewer.minecraft.TerrainBlocks;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.Configuration;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.List;
import java.util.stream.IntStream;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;

/**
 * The OpenGL side of the viewer: a hidden context with every renderer, the tree or forest scene on show and what it
 * sends to the GPU, and drawing one frame off screen. Everything here runs on the render thread, except
 * {@link #treeSize}.
 */
public final class ViewRenderer {
    static final float[][] LEVEL_COLORS = {
            {0.93f, 0.91f, 0.86f}, {0.98f, 0.58f, 0.22f}, {0.40f, 0.85f, 0.45f}, {0.40f, 0.68f, 1.00f},
            {0.85f, 0.50f, 0.95f},
    };
    private static final int SPLIT_DIVIDER = 2;
    /**
     * Degrees above the horizon a forest scene is first seen from.
     */
    private static final float SCENE_PITCH = 35;
    /**
     * The origin axes' length as a share of the camera's distance from the origin.
     */
    private static final float AXIS_SCREEN_SIZE = 0.06f;

    private final ViewerState state;
    private final OrbitCamera camera;
    private final MinecraftTextures textures;
    /**
     * The branch levels, by name, that a screenshot's --leaf-levels outlines along with the open level.
     */
    private final Set<String> outlinedLevels;
    private final Matrix4f view = new Matrix4f();
    private final Matrix4f projection = new Matrix4f();
    private final Matrix4f viewProjection = new Matrix4f();
    private GeneratedTree tree;
    private SpeciesPreset preset;
    private long window;
    private OffscreenTarget target;
    private LineRenderer sceneLines;
    private LineRenderer axisLines;
    private LineRenderer envelopeLines;
    /**
     * The crown radius points while the settings show the crown profile editor, or null.
     */
    private double @Nullable [][] editingProfile;
    /**
     * The current tree's height over its size scale, for converting the crown radius between blocks and shares of the
     * height. Written on the render thread, read by the settings.
     */
    private volatile double treeSize;
    private LineRenderer skeletonLines;
    private GlowRenderer haloLines;
    private int activeLevel = -1;
    /**
     * The leaf generators being edited, one bit each, which the density cloud brings out.
     */
    private int activeLeaves;
    private LineRenderer voxelLines;
    private LineRenderer forceLines;
    private GroundRenderer groundRenderer;
    private TerrainRenderer terrainRenderer;
    /**
     * The forest scene on show, or null when the single tree is. While a scene is on show, {@link #tree} is its forest.
     */
    private @Nullable Scene scene;
    /**
     * The single tree, kept while a scene is on show; newer trees replace it.
     */
    private GeneratedTree singleTree;
    private @Nullable ShadowMap shadowMap;
    private boolean shadowStale = true;
    private Vector3f sun = SunLight.DIRECTION;
    private OcclusionVolume occlusion;
    private boolean occlusionStale = true;
    /**
     * The shape classes that shaded the textured mesh now on screen, or null when there is none.
     */
    private @Nullable Set<ShapeClass> meshOccluders;
    private ForceMarkers.@Nullable Markers forceMarkers;
    private List<ViewPanel.Legend> levelLegend = List.of();
    private MeshRenderer meshes;
    private TexturedMesher.@Nullable Result texturedMesh;
    private DensityRenderer density;
    private @Nullable ByteBuffer framePixels;
    private boolean voxelLinesStale = true;
    private boolean frameStale = true;
    private String rendererName = "";
    private int leafVoxels;

    /**
     * @param state          The view settings.
     * @param camera         The camera every frame is drawn from.
     * @param textures       The Minecraft textures, when there are any.
     * @param tree           First tree to show.
     * @param preset         Preset the first tree came from.
     * @param outlinedLevels Branch levels to outline along with the open level.
     */
    public ViewRenderer(ViewerState state, OrbitCamera camera, MinecraftTextures textures, GeneratedTree tree,
                        SpeciesPreset preset, Set<String> outlinedLevels) {
        this.state = state;
        this.camera = camera;
        this.textures = textures;
        this.tree = tree;
        this.preset = preset;
        this.outlinedLevels = outlinedLevels;
    }

    /**
     * The twelve edges of one block, for the voxel grid overlay.
     *
     * @param lines Receives the edges.
     */
    private static void addCube(LineRenderer.Lines lines, int x, int y, int z) {
        float r = 0.42f;
        float g = 0.46f;
        float b = 0.52f;
        for (int a = 0; a < 2; a++) {
            for (int c = 0; c < 2; c++) {
                lines.add(x, y + a, z + c, x + 1, y + a, z + c, r, g, b);
                lines.add(x + a, y, z + c, x + a, y + 1, z + c, r, g, b);
                lines.add(x + a, y + c, z, x + a, y + c, z + 1, r, g, b);
            }
        }
    }

    /**
     * The glow around one level: one glow box for each of its segments.
     *
     * @param branches Every branch of the tree.
     * @param level    Level to glow, or -1 for none.
     */
    static GlowRenderer.Segments halo(List<Branch> branches, int level) {
        return halo(branches, branch -> branch.level() == level);
    }

    /**
     * The glow around the chosen branches: one glow box for each of their segments.
     *
     * @param branches Every branch of the tree.
     * @param outlined Which branches to glow.
     */
    static GlowRenderer.Segments halo(List<Branch> branches, java.util.function.Predicate<Branch> outlined) {
        GlowRenderer.Segments halo = new GlowRenderer.Segments();
        for (Branch branch : branches) {
            if (!outlined.test(branch)) {
                continue;
            }
            for (int i = 1; i < branch.nodes().size(); i++) {
                Vector3d a = branch.nodes().get(i - 1).position();
                Vector3d b = branch.nodes().get(i).position();
                halo.add((float) a.x(), (float) a.y(), (float) a.z(), (float) b.x(), (float) b.y(), (float) b.z());
            }
        }
        return halo;
    }

    /**
     * Creates a hidden OpenGL 3.3 context and every renderer. All drawing happens off screen; the window only shows the
     * finished image.
     */
    public void open() {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac")) {
            // On macOS, GLFW must run on the main thread, which AWT and Swing own. LWJGL's async build passes GLFW's work to
            // that thread instead, so no -XstartOnFirstThread is needed. AWT is started first so the main thread is ready.
            Configuration.GLFW_LIBRARY_NAME.set("glfw_async");
            Toolkit.getDefaultToolkit();
        }
        GLFWErrorCallback.createPrint(System.err).set();
        if (!glfwInit()) {
            throw new IllegalStateException("cannot initialize GLFW");
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
        window = glfwCreateWindow(16, 16, "Arbor", 0, 0);
        if (window == 0) {
            throw new IllegalStateException("cannot create an OpenGL 3.3 context");
        }
        glfwMakeContextCurrent(window);
        GL.createCapabilities();
        rendererName = glGetString(GL_RENDERER);
        target = new OffscreenTarget();
        sceneLines = new LineRenderer();
        axisLines = new LineRenderer();
        LineRenderer.Lines axes = new LineRenderer.Lines();
        // Lifted a little so they do not flicker against the grid lines through the origin.
        axes.add(0, 0.003f, 0, 1, 0.003f, 0, 0.95f, 0.3f, 0.3f);
        axes.add(0, 0, 0, 0, 1, 0, 0.3f, 0.95f, 0.4f);
        axes.add(0, 0.003f, 0, 0, 0.003f, 1, 0.35f, 0.55f, 1f);
        axisLines.upload(axes);
        skeletonLines = new LineRenderer();
        haloLines = new GlowRenderer();
        voxelLines = new LineRenderer();
        forceLines = new LineRenderer();
        envelopeLines = new LineRenderer();
        groundRenderer = new GroundRenderer();
        terrainRenderer = new TerrainRenderer();
        meshes = new MeshRenderer();
        density = new DensityRenderer();
        occlusion = new OcclusionVolume();
    }

    /**
     * The tree on show: the single tree, or while a scene is on show its forest.
     */
    public GeneratedTree tree() {
        return tree;
    }

    /**
     * Puts a tree on show in place of the current one; {@link #uploadTree} then sends it to the GPU.
     *
     * @param tree The tree.
     */
    public void setTree(GeneratedTree tree) {
        this.tree = tree;
    }

    /**
     * The design the tree on show, or the newest single tree, came from.
     */
    SpeciesPreset preset() {
        return preset;
    }

    /**
     * @param preset The design the tree on show came from.
     */
    public void setPreset(SpeciesPreset preset) {
        this.preset = preset;
    }

    /**
     * Whether a forest scene is on show in place of the single tree.
     */
    public boolean showsScene() {
        return scene != null;
    }

    /**
     * Keeps a newer single tree for when the scene on show is left.
     *
     * @param tree The newer tree.
     */
    public void keepSingleTree(GeneratedTree tree) {
        singleTree = tree;
    }

    /**
     * The current tree's height over its size scale. Read on the Swing thread.
     */
    public double treeSize() {
        return treeSize;
    }

    /**
     * The textured mesh on screen, or null when there is none.
     */
    public TexturedMesher.Result texturedMesh() {
        return texturedMesh;
    }

    /**
     * The sun and wind markers of the tree on show.
     */
    public ForceMarkers.Markers forceMarkers() {
        return forceMarkers;
    }

    /**
     * How many voxels of the tree on show hold leaves.
     */
    public int leafVoxels() {
        return leafVoxels;
    }

    /**
     * The graphics card's name.
     */
    public String rendererName() {
        return rendererName;
    }

    /**
     * Asks for a new frame, drawn the next time the window is given one.
     */
    public void markStale() {
        frameStale = true;
    }

    /**
     * Moves the sun of realistic lighting.
     *
     * @param direction Unit vector toward the sun.
     */
    void lightFrom(Vector3f direction) {
        sun = direction;
        shadowStale = true;
    }

    /**
     * Has the shadows and ambient occlusion rebuilt for the next frame, after what is shown changed.
     */
    public void lightingChanged() {
        shadowStale = true;
        occlusionStale = true;
    }

    /**
     * Outlines the branches of the open level.
     *
     * @param level Level to outline, or -1 for none.
     */
    public void showLevel(int level) {
        activeLevel = level;
        uploadHalo();
    }

    /**
     * Brings out the leaf generators being edited in the density cloud.
     *
     * @param mask The leaf generators, one bit each.
     */
    public void showLeaves(int mask) {
        activeLeaves = mask;
    }

    /**
     * Shows the crown envelope from the radius being edited.
     *
     * @param points The crown radius points, or null when the crown profile editor is closed.
     */
    public void showProfile(double[][] points) {
        editingProfile = points;
        uploadEnvelope();
    }

    /**
     * Sends a new tree to the GPU: the ground grid and axes, force markers, the skeleton colored by level, both block
     * meshes and the leaf density.
     *
     * @param mesh     Flat-color mesh for each shape class.
     * @param textured Textured meshes, or null without assets.
     */
    public void uploadTree(Map<ShapeClass, float[]> mesh, TexturedMesher.Result textured) {
        meshOccluders = textured == null ? null : textured.occluders();
        Bounds bounds = Bounds.of(tree);
        LineRenderer.Lines grid = new LineRenderer.Lines();
        int extent = (int) Math.ceil(Math.max(Math.max(Math.abs(bounds.min.x), Math.abs(bounds.max.x)),
                Math.max(Math.abs(bounds.min.z), Math.abs(bounds.max.z)))) + 4;
        GroundPlane ground = tree.ground();
        for (int i = -extent; i <= extent; i++) {
            float shade = i % 8 == 0 ? 0.34f : 0.2f;
            grid.add(i, (float) ground.heightAt(i, -extent), -extent, i, (float) ground.heightAt(i, extent), extent,
                    shade, shade, shade);
            grid.add(-extent, (float) ground.heightAt(-extent, i), i, extent, (float) ground.heightAt(extent, i), i,
                    shade, shade, shade);
        }
        if (!ground.flat()) {
            Vector3d normal = ground.normal().normalized().scale(Math.max(4, extent * 0.3));
            grid.add(0.5f, 0, 0.5f, 0.5f + (float) normal.x(), (float) normal.y(), 0.5f + (float) normal.z(),
                    1f, 0.55f, 0.85f);
        }
        sceneLines.upload(grid);
        // Wide enough to hold the longest shadow the angled sun can cast.
        groundRenderer.upload(ground, extent + 1.3f * (bounds.max.y - bounds.min.y));

        forceMarkers = ForceMarkers.build(preset.forceList(), tree.seed(), bounds.min, bounds.max);
        forceLines.upload(forceMarkers.lines());
        if (scene == null) {
            // The cage and the tree size are the single tree's; a forest has neither.
            uploadEnvelope();
        }

        LineRenderer.Lines branches = new LineRenderer.Lines();
        TreeMap<Integer, ViewPanel.Legend> legend = new TreeMap<>();
        for (Branch branch : tree.skeleton().branches()) {
            float[] color = LEVEL_COLORS[branch.level() % LEVEL_COLORS.length];
            legend.putIfAbsent(branch.level(), new ViewPanel.Legend(branch.level(), branch.levelName(), color));
            for (int i = 1; i < branch.nodes().size(); i++) {
                Vector3d a = branch.nodes().get(i - 1).position();
                Vector3d b = branch.nodes().get(i).position();
                branches.add((float) a.x(), (float) a.y(), (float) a.z(), (float) b.x(), (float) b.y(), (float) b.z(),
                        color[0], color[1], color[2]);
            }
        }
        skeletonLines.upload(branches);
        uploadHalo();
        levelLegend = List.copyOf(legend.values());
        meshes.upload(mesh);
        texturedMesh = textured;
        if (textured != null) {
            textures.renderer().upload(textured.meshes());
        }
        density.upload(tree.density());
        // Each leaf generator takes the color of the branch level it grows on, so leaves and branches read as a pair.
        List<float[]> leafColors = new ArrayList<>();
        for (var leaves : preset.leaves()) {
            int level = IntStream.range(0, preset.levels().size())
                    .filter(i -> preset.levels().get(i).name().equals(leaves.parent())).findFirst().orElse(0);
            leafColors.add(LEVEL_COLORS[level % LEVEL_COLORS.length]);
        }
        density.setOwnerColors(leafColors);
        leafVoxels = 0;
        for (float value : tree.density().data()) {
            if (value > 0) {
                leafVoxels++;
            }
        }
        voxelLinesStale = true;
        shadowStale = true;
        occlusionStale = true;
        frameStale = true;
    }

    /**
     * The up-to-date occupancy for ambient occlusion, in every lighting mode. It is rebuilt when the tree or what is
     * shown changes, so hidden shapes darken nothing.
     *
     * @return the occupancy.
     */
    private OcclusionVolume currentOcclusion() {
        if (occlusionStale) {
            occlusionStale = false;
            occlusion.upload(OcclusionVolume.build(tree.shapes(), state::isVisible));
        }
        return occlusion;
    }

    /**
     * The up-to-date shadow map for realistic lighting, or null for Minecraft shading.
     */
    private ShadowMap currentShadows() {
        if (!state.realisticLighting) {
            return null;
        }
        if (shadowMap == null) {
            shadowMap = new ShadowMap();
        }
        if (shadowStale) {
            shadowStale = false;
            Bounds bounds = scene != null ? sceneBounds() : Bounds.of(tree);
            shadowMap.render(bounds.min, bounds.max, sun, depth -> {
                if (state.drawsShapes() && state.useTextures && texturedMesh != null) {
                    textures.renderer().drawDepth(depth, state);
                } else if (state.drawsShapes()) {
                    meshes.drawDepth(depth, state);
                }
            });
        }
        return shadowMap;
    }

    /**
     * Rebuilds the voxel grid overlay, only when the tree changed since it was last built.
     */
    private void updateVoxelLines() {
        if (!voxelLinesStale) {
            return;
        }
        LineRenderer.Lines lines = new LineRenderer.Lines();
        tree.shapes().forEachSorted((x, y, z, shape) -> addCube(lines, x, y, z));
        voxelLines.upload(lines);
        voxelLinesStale = false;
    }

    /**
     * Fits the tree, and its sun and wind markers when they are shown.
     */
    public void frameTree() {
        if (scene != null) {
            // The whole ground from a little higher, so the trees stand apart.
            Bounds bounds = sceneBounds();
            camera.frame(bounds.min, bounds.max);
            camera.turnTo(camera.yaw(), SCENE_PITCH);
        } else if (state.showForces && forceMarkers != null) {
            camera.frame(forceMarkers.min(), forceMarkers.max());
        } else {
            Bounds bounds = Bounds.of(tree);
            camera.frame(bounds.min, bounds.max);
        }
    }

    /**
     * Meshes the tree or scene on show again after plants are shifted or put back.
     *
     * @param on Whether plants are shifted.
     */
    public void remeshPlants(boolean on) {
        TexturedMesher texturedMesher = textures.mesher();
        if (texturedMesher == null || tree == null) {
            return;
        }
        texturedMesher.setPlantOffsets(on);
        uploadTree(ShapeMesher.mesh(tree.shapes()), texturedMesher.mesh(tree.shapes(), tree.blocks(), shownOccluders()));
        frameStale = true;
    }

    /**
     * Rebuilds the textured mesh when solid blocks or leaves are shown or hidden: its corner shading counts only the
     * blocks shown, so hidden leaves leave no dark patches on the wood.
     *
     * @param worker The background generator, which shades later trees the same way.
     */
    public void reshadeIfShownChanged(GenerationWorker worker) {
        TexturedMesher texturedMesher = textures.mesher();
        if (texturedMesher == null || tree == null || meshOccluders == null) {
            return;
        }
        Set<ShapeClass> shown = shownOccluders();
        if (!shown.equals(meshOccluders)) {
            worker.useOccluders(shown);
            uploadTree(ShapeMesher.mesh(tree.shapes()), texturedMesher.mesh(tree.shapes(), tree.blocks(), shown));
            frameStale = true;
        }
    }

    /**
     * Shows a forest scene in place of the single tree, which is kept for {@link #leaveScene}, and frames the whole
     * scene.
     *
     * @param result A finished scene build.
     */
    public void showScene(SceneBuilder.Result result) {
        if (scene == null) {
            singleTree = tree;
        }
        scene = result.scene();
        tree = scene.forest();
        terrainRenderer.upload(result.ground().flat());
        float[] textured = result.ground().textured();
        TexturedRenderer texturedRenderer = textures.renderer();
        if (texturedRenderer != null) {
            texturedRenderer.uploadGround(textured == null ? new float[0] : textured);
        }
        uploadTree(result.mesh(), result.textured());
        frameTree();
    }

    /**
     * Shows the single tree again, the newest one made while the scene was on show, and frames it. Only called while a
     * scene is on show.
     */
    public void leaveScene() {
        TexturedMesher texturedMesher = textures.mesher();
        scene = null;
        tree = singleTree;
        singleTree = null;
        uploadTree(ShapeMesher.mesh(tree.shapes()),
                texturedMesher == null ? null : texturedMesher.mesh(tree.shapes(), tree.blocks(), shownOccluders()));
        frameTree();
    }

    /**
     * The shape classes shown whose blocks darken their neighbours in the textured mesh.
     */
    public Set<ShapeClass> shownOccluders() {
        Set<ShapeClass> shown = EnumSet.noneOf(ShapeClass.class);
        TexturedMesher.OCCLUDERS.stream().filter(state::isVisible).forEach(shown::add);
        return shown;
    }

    /**
     * The box holding the scene's trees and all of its ground.
     */
    private Bounds sceneBounds() {
        Bounds bounds = Bounds.of(tree);
        double[] range = scene.terrain().range();
        int size = scene.terrain().size();
        bounds.include(0, (float) Math.floor(range[0]) - 1 - TerrainBlocks.SKIRT, 0);
        bounds.include(size, (float) range[1], size);
        return bounds;
    }

    /**
     * Draws a new frame and hands it to the window, only when something changed and the view has a size.
     *
     * @param viewPanel  The window's 3D view.
     * @param viewWidth  View width in pixels.
     * @param viewHeight View height in pixels.
     */
    public void presentIfStale(ViewPanel viewPanel, int viewWidth, int viewHeight) {
        if (frameStale && viewWidth > 0 && viewHeight > 0) {
            frameStale = false;
            renderScene(viewWidth, viewHeight);
            int bytes = viewWidth * viewHeight * 4;
            if (framePixels == null || framePixels.capacity() < bytes) {
                framePixels = BufferUtils.createByteBuffer(bytes);
            }
            boolean split = state.mode == ViewerState.Mode.SPLIT;
            viewPanel.present(target.readPixels(framePixels), viewWidth, viewHeight,
                    split || state.drawsSkeleton() ? levelLegend : List.of(), split);
        }
    }

    /**
     * Draws one frame off screen and reads it back as an image, for a screenshot.
     *
     * @param width  Frame width in pixels.
     * @param height Frame height in pixels.
     */
    BufferedImage capture(int width, int height) {
        renderScene(width, height);
        return state.transparentBackground
                ? Screenshot.transparentImage(target.readPixels(), target.width(), target.height())
                : Screenshot.image(target.readPixels(), target.width(), target.height());
    }

    /**
     * Draws one frame off screen: the whole scene, or in split view the wireframe on the left and the blocks on the right
     * with a divider between.
     *
     * @param width  Frame width in pixels.
     * @param height Frame height in pixels.
     */
    private void renderScene(int width, int height) {
        // Branch view shows plain lines over the grid, without lighting or the white ground.
        ShadowMap shadows = state.drawsShapes() ? currentShadows() : null;
        target.ensureSize(width, height);
        target.bind();
        glEnable(GL_DEPTH_TEST);
        if (state.transparentBackground) {
            glClearColor(0, 0, 0, 0);
        } else {
            glClearColor(0.09f, 0.10f, 0.12f, 1);
        }
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        camera.view(view);
        if (state.mode == ViewerState.Mode.SPLIT) {
            int leftWidth = Math.max(1, (width - SPLIT_DIVIDER) / 2);
            int rightStart = leftWidth + SPLIT_DIVIDER;
            // Blocks first: the density cloud ends smoothing, since it reads depth from the resolved frame.
            usePane(rightStart, Math.max(1, width - rightStart), height);
            drawBlocks(shadows, false, false);
            usePane(0, leftWidth, height);
            if (scene != null) {
                drawSceneGround(null, null);
            } else {
                drawGrid();
            }
            drawSkeleton();
            drawEnvelope();
            drawDensity();
            drawForces();
            glEnable(GL_SCISSOR_TEST);
            glScissor(leftWidth, 0, SPLIT_DIVIDER, height);
            glClearColor(0.42f, 0.45f, 0.5f, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            glDisable(GL_SCISSOR_TEST);
        } else {
            usePane(0, width, height);
            drawBlocks(shadows, state.drawsSkeleton(), true);
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    /**
     * Both halves of split view use the one camera, each with its own aspect ratio.
     *
     * @param x      Left edge of the pane in pixels.
     * @param width  Pane width in pixels.
     * @param height Pane height in pixels.
     */
    private void usePane(int x, int width, int height) {
        glViewport(x, 0, width, height);
        camera.projection(projection, width / (float) height);
        projection.mul(view, viewProjection);
    }

    /**
     * Draws the ground grid and the axes at the origin, scaled with the camera's distance so they stay one size on
     * screen.
     */
    private void drawGrid() {
        sceneLines.draw(viewProjection);
        float length = camera.eye().length() * AXIS_SCREEN_SIZE;
        axisLines.draw(new Matrix4f(viewProjection).scale(length));
    }

    /**
     * Outlines the open level's branches in white, so it is clear which level is being edited.
     */
    private void uploadHalo() {
        haloLines.upload(halo(tree.skeleton().branches(),
                branch -> branch.level() == activeLevel || outlinedLevels.contains(branch.levelName())));
    }

    /**
     * Draws the branch lines on top of everything.
     */
    private void drawSkeleton() {
        glDisable(GL_DEPTH_TEST);
        // A white outline for every level, so it reads as a highlight rather than another level colour.
        haloLines.draw(viewProjection, 1f, 1f, 1f);
        skeletonLines.draw(viewProjection);
        glEnable(GL_DEPTH_TEST);
    }

    /**
     * Rebuilds the crown envelope's cage: from the radius being edited when there is one, otherwise from the preset
     * when it uses the envelope.
     */
    private void uploadEnvelope() {
        // The generator's own view of the preset: Simple sliders and this seed's size variety applied.
        SpeciesPreset grown = SimpleAdjuster.apply(preset).forSeed(tree.seed());
        treeSize = tree.skeleton().treeHeight() / grown.tree().sizeScale();
        ShapeControl control = grown.shapeControl();
        CrownEnvelope envelope = control.enabled() ? control.envelope(tree.seed()) : null;
        if (editingProfile != null) {
            double[] pairs = Arrays.stream(editingProfile).flatMapToDouble(Arrays::stream).toArray();
            try {
                Curve radius = Curve.of(pairs).scaled(preset.simple().crownWidth());
                envelope = new CrownEnvelope(control.crownBase(), radius, control.relativeRadius());
            } catch (IllegalArgumentException e) {
                // Points that do not make a curve yet; keep the preset's cage.
            }
        }
        LineRenderer.Lines cage = new LineRenderer.Lines();
        if (envelope != null) {
            for (double[] s : EnvelopeOutline.segments(envelope, tree.skeleton(), grown.tree().sizeScale())) {
                cage.add((float) s[0], (float) s[1], (float) s[2], (float) s[3], (float) s[4], (float) s[5],
                        0.55f, 0.75f, 0.95f);
            }
        }
        envelopeLines.upload(cage);
    }

    /**
     * Draws the crown envelope's cage, when shown or while its radius is being edited, hidden behind the blocks.
     */
    private void drawEnvelope() {
        if (scene == null && (state.showEnvelope || editingProfile != null)) {
            envelopeLines.draw(viewProjection);
        }
    }

    /**
     * Draws the force markers on top of everything, when shown.
     */
    private void drawForces() {
        if (state.showForces && scene == null) {
            glDisable(GL_DEPTH_TEST);
            forceLines.draw(viewProjection);
            glEnable(GL_DEPTH_TEST);
        }
    }

    /**
     * Draws the ground, the blocks (textured when possible), the voxel grid, the skeleton, the leaf density cloud and the
     * forces, as each is switched on.
     *
     * @param shadows      Shadow map, or null for Minecraft face shading.
     * @param withSkeleton Whether to draw the skeleton lines.
     * @param withDensity  Whether the leaf density cloud belongs in this pane; split view shows it with the wireframe.
     */
    private void drawBlocks(ShadowMap shadows, boolean withSkeleton, boolean withDensity) {
        if (!state.showGround) {
            // The screenshot sheets leave the ground out, so they can be cropped down to the tree.
        } else if (scene != null) {
            drawSceneGround(shadows, state.drawsShapes() ? currentOcclusion() : null);
        } else if (shadows != null) {
            groundRenderer.draw(viewProjection, shadows, currentOcclusion());
        } else {
            drawGrid();
        }
        if (state.drawsShapes()) {
            if (state.useTextures && texturedMesh != null) {
                textures.renderer().draw(viewProjection, state, shadows, currentOcclusion());
            } else {
                meshes.draw(viewProjection, state, shadows, currentOcclusion());
            }
        }
        if (state.drawsVoxelGrid()) {
            updateVoxelLines();
            voxelLines.draw(viewProjection);
        }
        if (withSkeleton) {
            drawSkeleton();
        }
        drawEnvelope();
        if (withDensity) {
            drawDensity();
        }
        drawForces();
    }

    /**
     * Draws the forest scene's block ground: textured when the textures are on and the ground was meshed with them,
     * otherwise in plain colours.
     *
     * @param shadows   Shadow map, or null for Minecraft face shading.
     * @param occlusion Occupancy for ambient occlusion, or null for none.
     */
    private void drawSceneGround(ShadowMap shadows, OcclusionVolume occlusion) {
        TexturedRenderer texturedRenderer = textures.renderer();
        if (state.useTextures && texturedRenderer != null && texturedRenderer.hasGround()) {
            texturedRenderer.drawGround(viewProjection, shadows, occlusion);
        } else {
            terrainRenderer.draw(viewProjection, shadows, occlusion);
        }
    }

    /**
     * Draws the leaf density cloud, when shown, hidden behind whatever is already drawn.
     */
    private void drawDensity() {
        if (state.showDensity && density.hasVolume()) {
            target.resolve();
            target.detachDepth();
            density.render(view, projection, target.depthTexture(), state.densityThreshold, state.densityOpacity,
                    state.leafView, activeLeaves);
            target.attachDepth();
        }
    }

    /**
     * Frees every GPU resource and ends GLFW. The scene builder, when there is one, is closed first.
     *
     * @param sceneBuilder Closed first, while the context still exists, when it was made; or null.
     */
    public void close(AutoCloseable sceneBuilder) {
        if (window == 0) {
            glfwTerminate();
            return;
        }
        for (AutoCloseable resource : new AutoCloseable[]{sceneBuilder, occlusion, shadowMap, groundRenderer, terrainRenderer, density, textures.renderer(), meshes, forceLines, envelopeLines, voxelLines, haloLines, skeletonLines, sceneLines, axisLines, target}) {
            ViewerApp.closeQuietly(resource);
        }
        glfwDestroyWindow(window);
        window = 0;
        glfwTerminate();
    }
}
