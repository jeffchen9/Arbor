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

package com.jeffch.arbor.viewer.minecraft;

import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.viewer.ViewerApp;
import com.jeffch.arbor.viewer.ViewerState;
import com.jeffch.arbor.viewer.render.TexturedMesher;
import com.jeffch.arbor.viewer.render.TexturedRenderer;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.prefs.Preferences;

/**
 * The Minecraft block models and textures the editor draws blocks with, and why there are none when no assets folder
 * could be used. Switching folders runs on the render thread.
 */
public final class MinecraftTextures {
    private static final String CONQUEST_JAR_KEY = "conquestJar";
    /** What was last read from disk, so a render worker reads it once and not for every picture. */
    private static @Nullable Read lastRead;
    private final ViewerState state;
    private volatile @Nullable TexturedMesher texturedMesher;
    private TexturedRenderer texturedRenderer;
    private @Nullable BlockModels blockModels;
    private @Nullable BlockCatalog blockCatalog;
    private String assetNotice;
    private String textureSource;
    private @Nullable Path assets;

    /**
     * The textures and models of an assets folder and Conquest Reforged jar.
     *
     * @param modified When that jar was last changed.
     */
    public record Read(Path folder, @Nullable Path conquest, long modified, TextureAtlas atlas, BlockModels models) {
        boolean of(Path folder, @Nullable Path conquest) {
            return folder.equals(this.folder) && Objects.equals(conquest, this.conquest) && lastChange(conquest) == modified;
        }
    }

    /**
     * Reads a folder's textures, unless they were the last ones read. Called ahead of {@link #use} on another thread, it
     * has them ready, or nearly, by the time they are needed.
     *
     * @param folder Folder holding {@code assets/minecraft}.
     */
    public static synchronized Read read(Path folder) {
        Path conquest = conquestJar();
        Read read = lastRead;
        if (read == null || !read.of(folder, conquest)) {
            read = new Read(folder, conquest, lastChange(conquest),
                    TextureAtlas.load(folder.resolve("assets").resolve("minecraft").resolve("textures").resolve("block"), conquest),
                    new BlockModels(folder));
            read.atlas().mipmaps();
            lastRead = read;
        }
        return read;
    }

    private static long lastChange(@Nullable Path file) {
        return file == null ? 0 : file.toFile().lastModified();
    }

    /**
     * @param state The view settings, whose block offsets a new mesher starts with.
     */
    public MinecraftTextures(ViewerState state) {
        this.state = state;
    }

    /**
     * Switches to the block models and textures in an assets folder, and returns the given tree's textured mesh.
     * Nothing changes unless every step works; otherwise null is returned and the notice says why. Runs on the render
     * thread.
     *
     * @param folder Folder holding {@code assets/minecraft}.
     * @param tree   The tree on show.
     */
    public TexturedMesher.Result use(Path folder, GeneratedTree tree) {
        TexturedRenderer renderer = null;
        try {
            Path textures = folder.resolve("assets").resolve("minecraft").resolve("textures");
            Read read = read(folder);
            TextureAtlas atlas = read.atlas();
            BlockModels models = read.models();
            TexturedMesher mesher = new TexturedMesher(models, atlas, new TintColors(textures.resolve("colormap")));
            mesher.setPlantOffsets(state.blockOffsets);
            renderer = new TexturedRenderer(atlas);
            TexturedMesher.Result first = mesher.mesh(tree.shapes(), tree.blocks());
            ViewerApp.closeQuietly(texturedRenderer);
            textureSource = folder.getFileName().toString();
            assets = folder;
            synchronized (this) {
                blockModels = models;
                blockCatalog = null;
            }
            texturedMesher = mesher;
            texturedRenderer = renderer;
            assetNotice = null;
            return first;
        } catch (RuntimeException e) {
            if (renderer != null) {
                renderer.close();
            }
            assetNotice = "Minecraft assets could not be loaded (" + e + "). Showing plain colours.";
            return null;
        }
    }

    /**
     * Meshes trees with the textures, or null when there are none.
     */
    public @Nullable TexturedMesher mesher() {
        return texturedMesher;
    }

    /**
     * Plains' grass and foliage tints, which the other biomes' derive from, or null when there are no textures.
     */
    public TintColors tints() {
        return texturedMesher == null ? null : texturedMesher.plains();
    }

    /**
     * Draws textured meshes, or null when there are no textures.
     */
    public TexturedRenderer renderer() {
        return texturedRenderer;
    }

    /**
     * The block names the assets know, or null when there are none.
     */
    public synchronized @Nullable BlockCatalog catalog() {
        // Looks through every model, which a screenshot has no use for.
        if (blockCatalog == null && blockModels != null) {
            blockCatalog = new BlockCatalog(blockModels.blockNames(), blockModels.crossedPlants(), blockModels::states);
        }
        return blockCatalog;
    }

    /**
     * Why found assets could not be loaded, or null.
     */
    public String notice() {
        return assetNotice;
    }

    /**
     * The name of the assets folder in use, or null.
     */
    public String source() {
        return textureSource;
    }

    /**
     * Why blocks show in plain colors or magenta, such as a Conquest Reforged tree with no wood
     * picked, or null when every block is textured.
     *
     * @param texturedMesh The textured mesh on screen, or null.
     * @param preset       The design on show.
     */
    public String textureNotice(TexturedMesher.Result texturedMesh, SpeciesPreset preset) {
        if (texturedMesher == null) {
            return assetNotice != null ? assetNotice
                    : "No Minecraft install found; use View > Locate Minecraft Jar. Showing plain colours.";
        }
        if (preset.shapes().conquest() && conquestJar() == null) {
            return "No Conquest Reforged textures; use View > Locate Conquest Reforged Jar.";
        }
        if (preset.unpicked().isPresent()) {
            return preset.unpicked().get();
        }
        if (texturedMesh != null && !texturedMesh.unknownBlocks().isEmpty()) {
            return "Unknown blocks (shown magenta): " + String.join(", ", texturedMesh.unknownBlocks());
        }
        return null;
    }

    /**
     * The assets folder in use, or null when there is none.
     */
    public @Nullable Path assets() {
        return assets;
    }

    /**
     * Remembers the Conquest Reforged jar to read textures from the next time assets are loaded.
     */
    public static void rememberConquestJar(Path jar) {
        Preferences.userNodeForPackage(ViewerApp.class).put(CONQUEST_JAR_KEY, jar.toString());
    }

    /**
     * The Conquest Reforged jar its textures are read from: the environment variable's, then the one the user picked.
     * Null when neither is there.
     */
    private static @Nullable Path conquestJar() {
        String given = System.getenv("ARBOR_CONQUEST_JAR");
        String jar = given != null ? given
                : Preferences.userNodeForPackage(ViewerApp.class).get(CONQUEST_JAR_KEY, null);
        return jar == null || !Files.isRegularFile(Path.of(jar)) ? null : Path.of(jar);
    }
}
