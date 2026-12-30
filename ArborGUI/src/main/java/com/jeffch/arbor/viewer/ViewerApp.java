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

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.preset.*;
import com.jeffch.arbor.viewer.minecraft.AssetsLocator;
import com.jeffch.arbor.viewer.minecraft.JarLocator;
import com.jeffch.arbor.viewer.minecraft.MinecraftAssets;
import com.jeffch.arbor.viewer.minecraft.MinecraftTextures;
import com.jeffch.arbor.viewer.render.*;
import com.jeffch.arbor.viewer.ui.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

import static org.lwjgl.glfw.GLFW.glfwPollEvents;

/**
 * The interactive tree viewer and one-frame screenshot renderer. This class starts the viewer and wires its parts
 * together, runs the render loop, and follows the preset being edited; {@link ViewRenderer} draws,
 * {@link ViewerLayout} lays the window out, {@link ScreenshotRenderer} makes the --screenshot images,
 * {@link ScenePreview} runs the sample scenes and {@link MinecraftTextures} and {@link JarLocator} handle the block
 * textures.
 */
public final class ViewerApp {
    private static final String SIMPLE_VIEW_KEY = "simpleTreeView";
    private static final String MINECRAFT_JAR_KEY = "minecraftJar";
    private static final int GL_FAILURE = 3;
    private static final long COMMAND_WAIT_MILLIS = 8;

    private final ViewerOptions options;
    private final ViewerState state;
    private final OrbitCamera camera = new OrbitCamera();
    private final LinkedBlockingQueue<Runnable> commands = new LinkedBlockingQueue<>();
    private final JPanel settingsHolder = new JPanel(new BorderLayout());
    private final MinecraftTextures textures;
    private final ViewRenderer renderer;
    private final ScenePreview scenes;
    private final GestureWatch gestures = new GestureWatch(this::statusChanged);
    private JFrame frame;
    private ViewPanel viewPanel;
    private ViewerLayout layout;
    private JarLocator jars;
    private ControlPanel panel;
    private PresetFiles files;
    private volatile SettingsPanel settingsPanel;
    private PresetDocument document;
    private volatile String sourceName;
    private Path watchedFile;
    private boolean frameNextTree;
    private long editorSeed;
    private GenerationWorker worker;
    private volatile PresetWatcher watcher;
    private boolean running = true;
    private int viewWidth;
    private int viewHeight;
    private String errorMessage;
    private PrintStream watchErrors;

    /**
     * @param options    Command line options.
     * @param tree       First tree to show.
     * @param preset     Preset the first tree came from.
     * @param document   The preset being edited, or null to open it from the options' file later.
     * @param sourceName Name of the preset shown in the window.
     */
    private ViewerApp(ViewerOptions options, GeneratedTree tree, SpeciesPreset preset, PresetDocument document,
                      String sourceName) {
        this.options = options;
        this.document = document;
        this.sourceName = sourceName;
        state = new ViewerState(options.seed());
        textures = new MinecraftTextures(state);
        renderer = new ViewRenderer(state, camera, textures, tree, preset, Set.copyOf(options.leafLevels()));
        scenes = new ScenePreview(state, () -> this.document, textures, renderer::shownOccluders, this::redrawAfter,
                this::showScene, this::leaveScene);
        state.realisticLighting = options.realisticLighting();
        state.setEnvironment(options.environment());
        state.setScene(options.sceneSettings());
        if (options.sceneSeed() != null) {
            state.sceneSeed = options.sceneSeed();
        }
        if (options.wireframe()) {
            state.mode = ViewerState.Mode.BRANCHES;
        }
        if (options.leafView() != null) {
            state.showDensity = true;
            state.leafView = options.leafView();
            if (options.leafThreshold() != null) {
                state.densityThreshold = options.leafThreshold().floatValue();
            }
            if (options.leafOpacity() != null) {
                state.densityOpacity = options.leafOpacity().floatValue();
            }
            renderer.showLeaves(leafMask(preset, options.leafLevels()));
            if (!options.wireframe()) {
                // Leaf blocks, and the plants growing on them, would hide the cloud the leaves stand for; the wood blocks stay
                // to place the leaves on the tree.
                ViewerState.FOLIAGE.forEach(shape -> state.setVisible(shape, false));
            }
        }
        editorSeed = options.seed();
    }

    /**
     * The leaf generators growing on the named branch levels, one bit each as the density cloud takes them.
     *
     * @param preset The tree design.
     * @param levels Branch level names.
     */
    public static int leafMask(SpeciesPreset preset, List<String> levels) {
        int mask = 0;
        for (int leaf = 0; leaf < Math.min(preset.leaves().size(), DensityRenderer.MAX_OWNERS); leaf++) {
            if (levels.contains(preset.leaves().get(leaf).parent())) {
                mask |= 1 << leaf;
            }
        }
        return mask;
    }

    /**
     * Why some of the named levels are not branch levels of the design, listing the ones it has, or null when all are.
     *
     * @param preset The tree design.
     * @param levels Branch level names.
     */
    public static String unknownLevels(SpeciesPreset preset, List<String> levels) {
        List<String> known = preset.levels().stream().map(level -> level.name()).toList();
        List<String> unknown = levels.stream().filter(name -> !known.contains(name)).toList();
        return unknown.isEmpty() ? null : "no branch level named " + String.join(", ", unknown) + "; the levels are "
                + String.join(", ", known);
    }

    /**
     * The surroundings the command line's environment options describe, as the Environment tab would set them.
     *
     * @param options Command line options.
     */
    public static Environment environment(ViewerOptions options) {
        ViewerState state = new ViewerState(options.seed());
        state.setEnvironment(options.environment());
        return state.environment();
    }

    /**
     * Opens the editor, or renders one screenshot without a window, and returns the exit code. With no preset given, the
     * editor starts on a new untitled tree.
     *
     * @param options Command line options.
     * @param out     Receives normal output.
     * @param err     Receives errors.
     */
    public static int run(ViewerOptions options, PrintStream out, PrintStream err) {
        getReady(options);
        boolean newTree = options.preset() == null;
        PresetDocument starting = newTree ? PresetFiles.newDocument() : null;
        SpeciesPreset preset = newTree ? starting.preset() : PresetLoader.load(options.preset());
        String unknown = unknownLevels(preset, options.leafLevels());
        if (unknown != null) {
            throw new PresetException(options.preset() + ": --leaf-levels: " + unknown);
        }
        // A scene grows the design as written: its settings carry the wind, sun and slope.
        SpeciesPreset design = preset;
        // The tree as the --wind, --sun and --slope options bend it, its force markers and ground included.
        preset = environment(options).applyTo(preset);
        GeneratedTree tree = TreeGenerator.generate(preset, options.seed());
        String source = newTree ? starting.displayName() : options.preset().getFileName().toString();
        ViewerApp app = new ViewerApp(options, tree, preset, starting, source);
        try {
            app.open();
            if (options.scene() && options.screenshot() != null) {
                app.showScene(app.scenes.buildNow(design));
            }
            if (options.screenshot() != null) {
                new ScreenshotRenderer(options, app.state, app.camera, app.renderer, app.textures).renderScreenshot();
                out.println("wrote " + options.screenshot());
            } else {
                app.startInteractive(err);
                if (options.scene()) {
                    SwingUtilities.invokeLater(app.scenes.panel()::startView);
                }
                app.loop();
            }
            return 0;
        } catch (IllegalStateException e) {
            err.println("viewer error: " + e.getMessage());
            return GL_FAILURE;
        } finally {
            app.close();
        }
    }

    /**
     * Reads the textures and fonts in the background while the first tree grows, as both take longer than the tree.
     */
    private static void getReady(ViewerOptions options) {
        Thread.ofPlatform().daemon().start(() -> {
            try {
                findAssets(options.assets()).ifPresent(MinecraftTextures::read);
            } catch (RuntimeException e) {
                // Loading them for the first tree meets the same problem and reports it.
            }
        });
        if (options.screenshot() != null) {
            Thread.ofPlatform().daemon().start(Screenshot::loadFonts);
        }
    }

    /**
     * Closes something during shutdown, ignoring any failure.
     *
     * @param resource Thing to close, or null.
     */
    public static void closeQuietly(AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Exception ignored) {
            // The process is exiting, so a failed cleanup has no effect.
        }
    }

    /**
     * The extracted Minecraft assets the editor uses: the --assets folder, then the environment variable, then a jar the
     * user picked, then the newest installed version. Empty when there are none.
     *
     * @param explicit Folder from --assets, or null.
     */
    public static Optional<Path> findAssets(Path explicit) {
        String pickedJar = Preferences.userNodeForPackage(ViewerApp.class).get(MINECRAFT_JAR_KEY, null);
        return AssetsLocator.find(explicit, System.getenv(AssetsLocator.ENVIRONMENT_VARIABLE), Path.of("").toAbsolutePath(),
                () -> MinecraftAssets.remembered(pickedJar, MinecraftAssets.cacheFolder()).or(MinecraftAssets::installed));
    }

    /**
     * Creates a hidden OpenGL 3.3 context and every renderer, loads the Minecraft assets if found, and shows the first
     * tree. All drawing happens off screen; the window only shows the finished image.
     */
    private void open() {
        renderer.open();
        TexturedMesher.Result firstTextured = loadAssets();
        renderer.uploadTree(ShapeMesher.mesh(renderer.tree().shapes()), firstTextured);
        renderer.frameTree();
    }

    /**
     * Loads block models and textures when an assets folder is found, and returns the first textured mesh. A jar the
     * user picked in an earlier session comes before the automatic search of the Minecraft install.
     */
    private TexturedMesher.Result loadAssets() {
        return findAssets(options.assets()).map(folder -> textures.use(folder, renderer.tree())).orElse(null);
    }

    /**
     * Opens the preset for editing, starts the background generator and builds the window.
     *
     * @param err Receives errors.
     */
    private void startInteractive(PrintStream err) {
        if (options.preset() != null) {
            document = PresetDocument.open(options.preset());
        }
        worker = new GenerationWorker(TreeGenerator::generate, textures.mesher());
        watchErrors = err;
        ControlPanel.Stats stats = stats();
        SettingsPanel.Context context = panelContext();
        try {
            SwingUtilities.invokeAndWait(() -> buildWindow(stats, context));
        } catch (InterruptedException | InvocationTargetException e) {
            throw new IllegalStateException("cannot open the viewer window: " + e);
        }
        if (textures.mesher() == null) {
            String reason = textures.notice();
            SwingUtilities.invokeLater(() -> jars.offerToLocateJar(reason));
        }
    }

    /**
     * Shows a picked jar's textures on the current tree and for every later tree, and remembers the jar for next time.
     * Runs on the render thread.
     *
     * @param jar    The picked jar.
     * @param folder Its extracted assets.
     */
    private void usePickedAssets(Path jar, Path folder) {
        if (showAssets(jar, folder)) {
            Preferences.userNodeForPackage(ViewerApp.class).put(MINECRAFT_JAR_KEY, jar.toString());
        }
    }

    /**
     * Loads assets and shows their textures, or says why they cannot be used.
     *
     * @return Whether they are in use now.
     */
    private boolean showAssets(Path jar, Path folder) {
        TexturedMesher.Result textured = textures.use(folder, renderer.tree());
        String problem = textured == null ? textures.notice() : null;
        if (textured != null) {
            worker.useTexturedMesher(textures.mesher());
            renderer.uploadTree(ShapeMesher.mesh(renderer.tree().shapes()), textured);
            renderer.lightingChanged();
        }
        ControlPanel.Stats stats = stats();
        SettingsPanel.Context context = panelContext();
        SwingUtilities.invokeLater(() -> {
            frame.setCursor(null);
            panel.showStats(stats);
            settingsPanel.showContext(context);
            if (problem != null) {
                jars.reportUnusableJar(jar, problem);
            }
        });
        return problem == null;
    }

    /**
     * Remembers a picked Conquest Reforged jar and shows its textures.
     */
    private void useConquestJar(Path jar) {
        MinecraftTextures.rememberConquestJar(jar);
        redrawAfter(() -> {
            // Without Minecraft's own textures there is nothing to add these to; they come once that jar is found.
            if (textures.assets() != null) {
                showAssets(jar, textures.assets());
            }
        });
    }

    /**
     * Follows outside edits to the current preset's file.
     */
    private void watchCurrentFile() {
        Path file = document.file();
        if (java.util.Objects.equals(file, watchedFile)) {
            return;
        }
        closeQuietly(watcher);
        watcher = null;
        watchedFile = file;
        if (file != null) {
            try {
                watcher = new PresetWatcher(file, () -> SwingUtilities.invokeLater(this::presetFileChanged));
            } catch (IOException e) {
                watchErrors.println("live reload is unavailable: " + e.getMessage());
            }
        }
    }

    /**
     * Puts a preset's settings in the window.
     *
     * @param context What the newest tree received.
     */
    private void attachSettings(SettingsPanel.Context context) {
        settingsHolder.removeAll();
        Preferences preferences = Preferences.userNodeForPackage(ViewerApp.class);
        SettingsPanel settings = new SettingsPanel(document, this::designChanged, this::statusChanged, files::startFrom,
                preferences.getBoolean(SIMPLE_VIEW_KEY, true),
                simple -> preferences.putBoolean(SIMPLE_VIEW_KEY, simple));
        settings.showContext(context);
        settings.showEnvironment(ScenePanel.page(new EnvironmentPanel(state, () -> {
            designChanged();
            settings.environmentChanged();
        }), scenes.panel()), state::environment);
        settings.onTreeSize(renderer::treeSize);
        settings.onLevelShown(level -> redrawAfter(() -> renderer.showLevel(level)));
        settings.onLeavesShown(mask -> redrawAfter(() -> renderer.showLeaves(mask)));
        settings.onProfileShown(points -> redrawAfter(() -> renderer.showProfile(points)));
        settingsPanel = settings;
        layout.fillRightPane();
        settingsHolder.add(settings, BorderLayout.CENTER);
        settingsHolder.revalidate();
        settingsHolder.repaint();
    }

    /**
     * Switches the editor to another preset and frames its first tree.
     *
     * @param next Preset to show.
     */
    void showDocument(PresetDocument next) {
        document = next;
        sourceName = next.displayName();
        attachSettings(new SettingsPanel.Context(textures.catalog(), Set.of()));
        watchCurrentFile();
        statusChanged();
        commands.add(() -> frameNextTree = true);
        designChanged();
        // A scene made from the old design must not stay on screen under the new one.
        scenes.panel().leave();
    }

    /**
     * Refreshes the File menu and the window title, which starts with * while there are unsaved changes.
     */
    private void statusChanged() {
        if (files == null || frame == null) {
            return;
        }
        // A drag is one undo step, so nothing is recorded until the button is up.
        if (!gestures.held()) {
            document.commit();
        }
        files.update();
        frame.setTitle((document.dirty() ? "*" : "") + sourceName + " - Arbor");
        if (layout != null) {
            layout.titleViewWindow(sourceName);
        }
    }

    /**
     * The preset being edited.
     */
    PresetDocument document() {
        return document;
    }

    /**
     * Whether an export is running, so the program does not exit in the middle of one.
     */
    boolean exporting() {
        return settingsPanel.exporting();
    }

    /**
     * Called after a save, which may have given the preset a new file.
     */
    void presetSaved() {
        sourceName = document.displayName();
        watchCurrentFile();
        settingsPanel.refresh();
    }

    /**
     * Throws away unsaved edits.
     */
    void revertPreset() {
        settingsPanel.revert();
    }

    /**
     * Takes back the newest change to the design.
     */
    void undo() {
        settingsPanel.undo();
    }

    /**
     * Makes the change that was last undone again.
     */
    void redo() {
        settingsPanel.redo();
    }

    /**
     * Asks the render loop to stop.
     */
    void exitViewer() {
        commands.add(() -> running = false);
    }

    /**
     * Orbits the camera by a mouse drag.
     *
     * @param dx Horizontal drag in pixels.
     * @param dy Vertical drag in pixels.
     */
    void orbitCamera(double dx, double dy) {
        redrawAfter(() -> camera.orbit(dx, dy));
    }

    /**
     * Pans the camera by a mouse drag.
     *
     * @param dx Horizontal drag in pixels.
     * @param dy Vertical drag in pixels.
     */
    void panCamera(double dx, double dy) {
        redrawAfter(() -> camera.pan(dx, dy, Math.max(1, viewHeight)));
    }

    /**
     * Zooms the camera by mouse wheel ticks.
     *
     * @param ticks Wheel ticks.
     */
    void zoomCamera(double ticks) {
        redrawAfter(() -> camera.zoom(ticks));
    }

    /**
     * Renders at the view's new size from the next frame.
     *
     * @param width  View width in pixels.
     * @param height View height in pixels.
     */
    void viewResized(int width, int height) {
        redrawAfter(() -> {
            viewWidth = width;
            viewHeight = height;
        });
    }

    /**
     * Builds the editor window, its File and View menus, and lays it out as one screen or split screen, whichever was
     * used last.
     *
     * @param stats   The first tree's numbers.
     * @param context What the first tree received.
     */
    private void buildWindow(ControlPanel.Stats stats, SettingsPanel.Context context) {
        UiParts.applyTheme();
        viewPanel = new ViewPanel(this);
        Consumer<Consumer<ViewerState>> viewEdit = edit -> redrawAfter(() -> {
            edit.accept(state);
            renderer.lightingChanged();
        });
        panel = new ControlPanel(state, viewEdit, seed -> {
            editorSeed = seed;
            requestGeneration();
        }, () -> redrawAfter(renderer::frameTree));
        panel.showStats(stats);
        viewPanel.showOver(panel.viewControls());
        frame = new JFrame("Arbor");
        frame.setIconImages(com.formdev.flatlaf.extras.FlatSVGUtils.createWindowIconImages("/icons/arbor.svg"));
        frame.setLayout(new BorderLayout());
        files = new PresetFiles(frame, this);
        // The design named on the command line was opened too.
        if (document.file() != null) {
            files.remember(document.file());
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(gestures, AWTEvent.MOUSE_EVENT_MASK);
        // Made once, so a scene on show and one being built outlast a switch to another design.
        ScenePanel scenePanel = scenes.openPanel();
        jars = new JarLocator(frame, (jar, folder) -> redrawAfter(() -> usePickedAssets(jar, folder)));
        layout = new ViewerLayout(frame, panel, viewPanel, settingsHolder, state, scenePanel, () -> settingsPanel,
                on -> commands.add(() -> renderer.remeshPlants(on)), jars::locateMinecraftJar,
                () -> jars.locateConquestJar(this::useConquestJar), this::statusChanged);
        attachSettings(context);
        JMenuBar menuBar = files.menuBar();
        layout.addViewMenu(menuBar);
        frame.setJMenuBar(menuBar);
        watchCurrentFile();
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                files.exit();
            }
        });
        layout.show();
        statusChanged();
    }

    /**
     * Runs a change on the render thread and draws a new frame.
     *
     * @param change Change to run.
     */
    private void redrawAfter(Runnable change) {
        commands.add(() -> {
            change.run();
            renderer.markStale();
        });
    }

    /**
     * When the preset's file changes on disk: reloads it if there are no unsaved edits, otherwise just warns.
     */
    private void presetFileChanged() {
        if (document.reloadFromDisk()) {
            settingsPanel.reloaded();
            designChanged();
        } else {
            settingsPanel.refresh();
        }
    }

    /**
     * What the settings panel shows about the current tree: its blocks, active plant layers and unknown blocks.
     */
    private SettingsPanel.Context panelContext() {
        TexturedMesher.Result texturedMesh = renderer.texturedMesh();
        return new SettingsPanel.Context(textures.catalog(),
                texturedMesh == null ? Set.of() : texturedMesh.unknownBlocks(), textures.tints());
    }

    /**
     * The render thread: runs queued commands, takes any finished tree, and redraws only when something changed, handing
     * each frame to the window.
     */
    private void loop() {
        try {
            while (running) {
                Runnable command = commands.poll(COMMAND_WAIT_MILLIS, TimeUnit.MILLISECONDS);
                while (command != null) {
                    command.run();
                    command = commands.poll();
                }
                glfwPollEvents();
                applyGeneration();
                renderer.reshadeIfShownChanged(worker);
                renderer.presentIfStale(viewPanel, viewWidth, viewHeight);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Called on the Swing thread.
     */
    private void requestGeneration() {
        // The Environment tab bends the design for the preview only; the document keeps the design as written.
        worker.request(state.environment().applyTo(document.preset()), editorSeed);
    }

    /**
     * After a change to the design or its environment: a new single tree, and a scene on show no longer matches. Called
     * on the Swing thread.
     */
    private void designChanged() {
        requestGeneration();
        ScenePanel scenePanel = scenes.panel();
        if (scenePanel != null) {
            scenePanel.settingsChanged();
        }
    }

    /**
     * Shows a forest scene in place of the single tree and updates the stats and settings panels. Runs on the render
     * thread.
     *
     * @param result A finished scene build.
     */
    private void showScene(SceneBuilder.Result result) {
        renderer.showScene(result);
        sendStats();
    }

    /**
     * Shows the single tree again, the newest one made while the scene was on show, frames it and updates the stats and
     * settings panels. Runs on the render thread.
     */
    private void leaveScene() {
        if (!renderer.showsScene()) {
            return;
        }
        frameNextTree = false;
        renderer.leaveScene();
        sendStats();
    }

    /**
     * Updates the stats and settings panels for the tree on show, when the window is open.
     */
    private void sendStats() {
        if (panel == null) {
            return;
        }
        ControlPanel.Stats stats = stats();
        SettingsPanel.Context context = panelContext();
        SwingUtilities.invokeLater(() -> {
            panel.showStats(stats);
            settingsPanel.showContext(context);
        });
    }

    /**
     * Shows the newest finished tree, or its error, and updates the stats and settings panels. While a scene is on show,
     * the tree is kept for when the single tree shows again.
     */
    private void applyGeneration() {
        worker.pollLatest().ifPresent(result -> {
            if (result.isSuccess() && renderer.showsScene()) {
                renderer.keepSingleTree(result.tree());
                renderer.setPreset(result.preset());
                errorMessage = null;
            } else if (result.isSuccess()) {
                renderer.setTree(result.tree());
                renderer.setPreset(result.preset());
                errorMessage = null;
                renderer.uploadTree(result.mesh(), result.textured());
                if (frameNextTree) {
                    frameNextTree = false;
                    renderer.frameTree();
                }
            } else {
                errorMessage = result.error();
            }
            ControlPanel.Stats stats = stats();
            SettingsPanel.Context context = panelContext();
            SwingUtilities.invokeLater(() -> {
                panel.showStats(stats);
                settingsPanel.showContext(context);
            });
        });
    }

    /**
     * The numbers the stats panel shows for the current tree.
     */
    private ControlPanel.Stats stats() {
        GeneratedTree tree = renderer.tree();
        int[] dimensions = new int[3];
        if (!tree.shapes().isEmpty()) {
            int[] low = tree.shapes().min();
            int[] high = tree.shapes().max();
            for (int i = 0; i < 3; i++) {
                dimensions[i] = high[i] - low[i] + 1;
            }
        }
        return new ControlPanel.Stats(sourceName, dimensions, Map.copyOf(tree.shapes().counts()), renderer.leafVoxels(),
                tree.generationNanos() / 1e6, renderer.rendererName(), errorMessage,
                textures.textureNotice(renderer.texturedMesh(), document.preset()), renderer.forceMarkers().summary(),
                tree.ground().degrees(), textures.source());
    }

    /**
     * Stops the watcher, generator and export, closes the window and frees every GPU resource.
     */
    private void close() {
        closeQuietly(watcher);
        closeQuietly(worker);
        closeQuietly(settingsPanel == null ? null : settingsPanel::close);
        if (frame != null) {
            SwingUtilities.invokeLater(frame::dispose);
        }
        renderer.close(scenes);
    }
}
