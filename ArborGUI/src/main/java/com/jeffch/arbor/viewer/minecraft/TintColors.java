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

import com.jeffch.arbor.viewer.render.PngFile;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Grass and foliage tints of a biome, sampled from the colormaps; plains unless asked for another.
 */
public final class TintColors {
    /**
     * Colormap column for plains temperature 0.8: (1 - 0.8) * 255, written out because the double product truncates to 50.
     */
    private static final int X = 51;
    /**
     * Colormap row for plains downfall 0.4: (1 - 0.4 * 0.8) * 255.
     */
    private static final int Y = 173;
    private static final Set<String> GRASSY = Set.of("grass", "short_grass", "tall_grass", "fern", "large_fern",
            "potted_fern", "bush", "grass_block", "pink_petals", "wildflowers", "sugar_cane");
    private static final float[] WHITE = {1f, 1f, 1f};
    private static final float[] GRASS_FALLBACK = rgb(0x91BD59);
    private static final float[] FOLIAGE_FALLBACK = rgb(0x77AB2F);
    private static final float[] DRY_FALLBACK = rgb(0x8A7A3A);

    private final PngFile[] maps;
    private final float[] grass, foliage, dry;
    private final Map<String, TintColors> biomes = new ConcurrentHashMap<>();

    /**
     * Reads the biome color maps, or uses typical colors when a map is missing.
     *
     * @param folder Assets folder holding the color maps.
     */
    public TintColors(Path folder) {
        maps = folder == null ? new PngFile[3] : new PngFile[]{PngFile.read(folder.resolve("grass.png")),
                PngFile.read(folder.resolve("foliage.png")), PngFile.read(folder.resolve("dry_foliage.png"))};
        grass = sample(maps[0], X, Y, GRASS_FALLBACK);
        foliage = sample(maps[1], X, Y, FOLIAGE_FALLBACK);
        dry = sample(maps[2], X, Y, DRY_FALLBACK);
    }

    private TintColors(PngFile[] maps, float[] grass, float[] foliage, float[] dry) {
        this.maps = maps;
        this.grass = grass;
        this.foliage = foliage;
        this.dry = dry;
    }

    /**
     * One color from a color map, at a spot given in 256 by 256 units.
     *
     * @param png      Color map, or null when it cannot be read.
     * @param fallback Color used when the map cannot be read.
     */
    private static float[] sample(PngFile png, int x, int y, float[] fallback) {
        if (png == null) return fallback;
        return rgb(png.argb()[Math.min(y * png.height() / 256, png.height() - 1) * png.width()
                + Math.min(x * png.width() / 256, png.width() - 1)]);
    }

    private static float[] rgb(int hex) {
        return new float[]{((hex >> 16) & 255) / 255f, ((hex >> 8) & 255) / 255f, (hex & 255) / 255f};
    }

    /**
     * One of the color maps as an image, or null when it was not found.
     *
     * @param foliage True for the foliage map, false for the grass map.
     */
    public java.awt.image.BufferedImage colormap(boolean foliage) {
        PngFile png = maps[foliage ? 1 : 0];
        if (png == null) {
            return null;
        }
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(png.width(), png.height(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, png.width(), png.height(), png.argb(), 0, png.width());
        return image;
    }

    /**
     * The tints of a biome, which are written into {@link Biomes} and need no color map. Where the name is missing or no
     * biome of the game has it, as for a data pack's own, these tints, sampled at plains' spot on the color maps.
     *
     * @param name Biome name, with or without {@code minecraft:}; null for none.
     */
    public TintColors forBiome(String name) {
        String key = Biomes.normalize(name);
        return key == null || !Biomes.known(key) ? this
                : biomes.computeIfAbsent(key, k -> biome(Biomes.biome(k)));
    }

    private TintColors biome(Biomes.Biome biome) {
        return new TintColors(maps, rgb(biome.grass()), rgb(biome.foliage()), rgb(biome.dry()));
    }

    /**
     * RGB 0..1 for a block; tintIndex -1 means no tint.
     *
     * @param blockName Block name.
     * @param tintIndex Tint index from the model face.
     */
    public float[] color(String blockName, int tintIndex) {
        if (tintIndex < 0) return WHITE.clone();
        String n = blockName.substring(blockName.lastIndexOf(':') + 1);
        if (n.equals("spruce_leaves")) return rgb(0x619961);
        if (n.equals("birch_leaves")) return rgb(0x80A755);
        if (n.equals("cherry_leaves") || n.equals("pale_oak_leaves")) return WHITE.clone();
        if (n.equals("lily_pad")) return rgb(0x208030);
        if (n.equals("melon_stem") || n.equals("pumpkin_stem")) return rgb(0x00FF00);
        if (n.equals("attached_melon_stem") || n.equals("attached_pumpkin_stem")) return rgb(0xE0C71C);
        if (n.equals("redstone_wire")) return rgb(0x4B0000);
        if (n.equals("water_cauldron")) return rgb(0x3F76E4);
        if (n.equals("leaf_litter")) return dry.clone();
        if (n.endsWith("_leaves") || n.equals("vine") || n.endsWith("_downward_branches")) return foliage.clone();
        // Other models may ask for a tint the game never gives them, as the bamboo sapling does.
        return GRASSY.contains(n) ? grass.clone() : WHITE.clone();
    }
}
