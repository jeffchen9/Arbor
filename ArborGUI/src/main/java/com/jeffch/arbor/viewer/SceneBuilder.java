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

import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.scene.Scene;
import com.jeffch.arbor.scene.SceneSettings;
import com.jeffch.arbor.shape.ShapeClass;
import com.jeffch.arbor.viewer.minecraft.TerrainBlocks;
import com.jeffch.arbor.viewer.render.ShapeMesher;
import com.jeffch.arbor.viewer.render.TerrainRenderer;
import com.jeffch.arbor.viewer.render.TexturedMesher;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Grows and meshes a forest scene on a background thread, one at a time: a new build cancels the one before it.
 */
public final class SceneBuilder implements AutoCloseable {
    private final Generator generator;
    private AtomicBoolean stop;
    private long builds;

    /**
     * @param generator Makes the scenes.
     */
    public SceneBuilder(Generator generator) {
        this.generator = generator;
    }

    /**
     * Starts building a scene, cancelling any build still running, and returns the new build's id.
     *
     * @param preset    Species to plant, as designed: the settings carry the wind, sun and slope.
     * @param settings  Scene settings.
     * @param mesher    Builds the textured mesh, or null for none.
     * @param occluders The shape classes shown, whose blocks darken their neighbours in the textured mesh.
     * @param progress  Receives the number of trees finished so far, on the build thread.
     * @param done      Receives the result on the build thread, unless the build was cancelled.
     */
    synchronized long start(SpeciesPreset preset, SceneSettings settings, @Nullable TexturedMesher mesher,
                            Set<ShapeClass> occluders, IntConsumer progress, Consumer<Result> done) {
        cancel();
        AtomicBoolean cancelled = new AtomicBoolean();
        stop = cancelled;
        long id = ++builds;
        Thread thread = new Thread(() -> {
            Result result = build(id, preset, settings, mesher, occluders, progress, cancelled::get);
            if (!cancelled.get()) {
                done.accept(result);
            }
        }, "forest-scene");
        thread.setDaemon(true);
        thread.start();
        return id;
    }

    /**
     * Stops the build that is running, if any, after the tree it is on.
     */
    synchronized void cancel() {
        if (stop != null) {
            stop.set(true);
            stop = null;
        }
    }

    /**
     * Grows and meshes one scene, turning any failure into a readable error.
     *
     * @param id        Build id.
     * @param preset    Species to plant.
     * @param settings  Scene settings.
     * @param mesher    Builds the textured mesh, or null for none.
     * @param occluders The shape classes shown.
     * @param progress  Receives the number of trees finished so far.
     * @param cancelled Whether to stop.
     * @return The result; its scene is null when cancelled.
     */
    public Result build(long id, SpeciesPreset preset, SceneSettings settings, @Nullable TexturedMesher mesher,
                        Set<ShapeClass> occluders, IntConsumer progress, BooleanSupplier cancelled) {
        try {
            Scene scene = generator.generate(preset, settings, progress, cancelled);
            if (scene == null || cancelled.getAsBoolean()) {
                return new Result(id, null, null, null, null, null);
            }
            if (mesher != null) {
                mesher.setBiome(preset.tree().biome());
            }
            Map<ShapeClass, float[]> mesh = ShapeMesher.mesh(scene.forest().shapes());
            TexturedMesher.Result textured = mesher == null ? null
                    : mesher.mesh(scene.forest().shapes(), scene.forest().blocks(), occluders);
            List<TerrainBlocks.Face> faces = TerrainBlocks.faces(scene.terrain().size(),
                    TerrainBlocks.tops(scene.terrain()));
            Ground ground = new Ground(TerrainRenderer.mesh(faces), mesher == null ? null : mesher.terrain(faces));
            return new Result(id, scene, mesh, textured, ground, null);
        } catch (OutOfMemoryError e) {
            return new Result(id, null, null, null, null, "the scene needs too much memory; lower the tree density");
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new Result(id, null, null, null, null, message);
        }
    }

    /**
     * Cancels any build that is running.
     */
    @Override
    public void close() {
        cancel();
    }

    /**
     * Makes a scene, as {@link com.jeffch.arbor.scene.SceneGenerator#generate} does.
     */
    @FunctionalInterface
    public interface Generator {
        /**
         * Generates a scene.
         *
         * @param preset    Species to plant.
         * @param settings  Scene settings.
         * @param progress  Receives the number of trees finished so far.
         * @param cancelled Turns true when the work should stop.
         * @return The scene, or null when cancelled.
         */
        Scene generate(SpeciesPreset preset, SceneSettings settings, IntConsumer progress, BooleanSupplier cancelled);
    }

    /**
     * A finished build: the scene with its meshes, or an error, or neither when it was cancelled.
     *
     * @param id       Build id.
     * @param scene    The scene, or null.
     * @param mesh     Flat-color mesh of the forest for each shape class.
     * @param textured Textured meshes of the forest, or null without assets.
     * @param ground   The scene's block ground.
     * @param error    Why it failed, or null.
     */
    public record Result(long id, Scene scene, Map<ShapeClass, float[]> mesh, TexturedMesher.Result textured,
                         Ground ground,
                         String error) {
    }

    /**
     * A scene's block ground, meshed both ways.
     *
     * @param flat     Plain-colour meshes.
     * @param textured Textured vertices, or null without assets.
     */
    public record Ground(TerrainRenderer.Flat flat, float[] textured) {
    }
}
