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

import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.PresetException;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.scene.SceneGenerator;
import com.jeffch.arbor.shape.ShapeClass;
import com.jeffch.arbor.viewer.minecraft.MinecraftTextures;
import com.jeffch.arbor.viewer.ui.ScenePanel;

import javax.swing.*;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Environment Preview's sample forest scenes: the Scene panel, the builds it starts in the background, and handing
 * a finished scene to the render thread.
 */
final class ScenePreview implements AutoCloseable {
    private final SceneBuilder sceneBuilder = new SceneBuilder(SceneGenerator::generate);
    private final ViewerState state;
    private final Supplier<PresetDocument> document;
    private final MinecraftTextures textures;
    private final Supplier<Set<ShapeClass>> shownOccluders;
    private final Consumer<Runnable> redrawAfter;
    private final Consumer<SceneBuilder.Result> showScene;
    private final Runnable leaveScene;
    /**
     * Id of the scene build whose result is wanted, or 0 for none. Set on the Swing thread.
     */
    private volatile long sceneBuild;
    private ScenePanel scenePanel;

    /**
     * @param state          The view settings, holding the scene settings.
     * @param document       The preset being edited, read on the Swing thread.
     * @param textures       The Minecraft textures, when there are any.
     * @param shownOccluders The shape classes shown whose blocks darken their neighbours.
     * @param redrawAfter    Runs a change on the render thread and draws a new frame.
     * @param showScene      Shows a finished scene; runs on the render thread.
     * @param leaveScene     Goes back to the single tree; runs on the render thread.
     */
    ScenePreview(ViewerState state, Supplier<PresetDocument> document, MinecraftTextures textures,
                 Supplier<Set<ShapeClass>> shownOccluders, Consumer<Runnable> redrawAfter,
                 Consumer<SceneBuilder.Result> showScene, Runnable leaveScene) {
        this.state = state;
        this.document = document;
        this.textures = textures;
        this.shownOccluders = shownOccluders;
        this.redrawAfter = redrawAfter;
        this.showScene = showScene;
        this.leaveScene = leaveScene;
    }

    /**
     * Makes the Scene panel. Made once, so a scene on show and one being built outlast a switch to another design. Called
     * on the Swing thread.
     */
    ScenePanel openPanel() {
        scenePanel = new ScenePanel(state, sceneActions());
        return scenePanel;
    }

    /**
     * The Scene panel, or null before the window is built.
     */
    ScenePanel panel() {
        return scenePanel;
    }

    /**
     * What the Sample scene buttons do. Called on the Swing thread.
     */
    private ScenePanel.Actions sceneActions() {
        return new ScenePanel.Actions() {
            @Override
            public void view(com.jeffch.arbor.scene.SceneSettings settings) {
                // Read here, on the Swing thread, before the build starts: the design as written, not as the environment
                // bends the single tree, since the settings carry the wind, sun and slope.
                SpeciesPreset design = document.get().preset();
                sceneBuild = sceneBuilder.start(design, settings, textures.mesher(), shownOccluders.get(),
                        trees -> SwingUtilities.invokeLater(() -> scenePanel.progress(trees)), ScenePreview.this::sceneBuilt);
            }

            @Override
            public void cancel() {
                sceneBuild = 0;
                sceneBuilder.cancel();
            }

            @Override
            public void back() {
                redrawAfter.accept(leaveScene);
            }
        };
    }

    /**
     * Takes a finished scene build: shows the scene, or tells the panel why it failed. Results of builds no longer
     * wanted are dropped. Called on the build thread.
     *
     * @param result The finished build.
     */
    private void sceneBuilt(SceneBuilder.Result result) {
        if (result.id() != sceneBuild) {
            return;
        }
        if (result.error() != null) {
            SwingUtilities.invokeLater(() -> scenePanel.failed(result.error()));
        } else if (result.scene() != null) {
            redrawAfter.accept(() -> showScene.accept(result));
            SwingUtilities.invokeLater(() -> scenePanel.finished(result.scene().trees().size(), result.scene().nanos()));
        }
    }

    /**
     * Builds the scene the command line describes, for a screenshot.
     *
     * @param design The design as written.
     * @return the finished build, holding a scene.
     */
    SceneBuilder.Result buildNow(SpeciesPreset design) {
        SceneBuilder.Result result = sceneBuilder.build(0, design, state.sceneSettings(), textures.mesher(),
                shownOccluders.get(), trees -> {
                }, () -> false);
        if (result.scene() == null) {
            throw new PresetException("cannot build the scene: " + result.error());
        }
        return result;
    }

    /**
     * Stops any scene build.
     */
    @Override
    public void close() {
        sceneBuilder.close();
    }
}
