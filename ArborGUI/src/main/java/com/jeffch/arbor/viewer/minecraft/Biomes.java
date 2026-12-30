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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The biomes the game ships with, each with its climate, which places it on the color map, and the grass, foliage and
 * dry foliage colors it gives. The colors are the game's own, written out here so no color map is needed to know them.
 */
public final class Biomes {
    public static final String PLAINS = "minecraft:plains";
    private static final Map<String, Biome> BIOMES = new TreeMap<>();
    /**
     * The biomes drawn as dots on the color map, one for each spot on it that people choose by.
     */
    private static final List<String> MAPPED = Stream.of("plains", "forest", "birch_forest", "taiga",
                    "old_growth_pine_taiga", "snowy_taiga", "snowy_plains", "snowy_beach", "jungle", "sparse_jungle", "desert",
                    "savanna", "savanna_plateau", "windswept_savanna", "meadow", "grove", "snowy_slopes", "frozen_peaks",
                    "stony_peaks", "windswept_hills", "mushroom_fields", "ocean", "frozen_ocean").map(name -> "minecraft:" + name)
            .toList();

    static {
        add("badlands", 2.0, 0.0, 0x90814D, 0x9E814D, 0xA38046, true);
        add("bamboo_jungle", 0.95, 0.9, 0x59C93C, 0x30BB0B, 0xA36346, false);
        add("basalt_deltas", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("beach", 0.8, 0.4, 0x91BD59, 0x77AB2F, 0xA37546, false);
        add("birch_forest", 0.6, 0.6, 0x88BB67, 0x6BA941, 0xA37246, false);
        add("cherry_grove", 0.5, 0.8, 0xB6DB61, 0xB6DB61, 0xA17148, true);
        add("cold_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("crimson_forest", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("dark_forest", 0.7, 0.8, 0x507A32, 0x58AE31, 0xA36D46, true);
        add("deep_cold_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("deep_dark", 0.8, 0.4, 0x91BD59, 0x77AB2F, 0xA37546, false);
        add("deep_frozen_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("deep_lukewarm_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("deep_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("desert", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("dripstone_caves", 0.8, 0.4, 0x91BD59, 0x77AB2F, 0xA37546, false);
        add("end_barrens", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("end_highlands", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("end_midlands", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("eroded_badlands", 2.0, 0.0, 0x90814D, 0x9E814D, 0xA38046, true);
        add("flower_forest", 0.7, 0.8, 0x79C05B, 0x58AE31, 0xA36D46, false);
        add("forest", 0.7, 0.8, 0x79C05B, 0x58AE31, 0xA36D46, false);
        add("frozen_ocean", 0.0, 0.5, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("frozen_peaks", -0.7, 0.9, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("frozen_river", 0.0, 0.5, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("grove", -0.2, 0.8, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("ice_spikes", 0.0, 0.5, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("jagged_peaks", -0.7, 0.9, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("jungle", 0.95, 0.9, 0x59C93C, 0x30BB0B, 0xA36346, false);
        add("lukewarm_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("lush_caves", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("mangrove_swamp", 0.8, 0.9, 0x6A7039, 0x8DB127, 0xA36946, true);
        add("meadow", 0.5, 0.8, 0x83BB6E, 0x64A949, 0xA17148, false);
        add("mushroom_fields", 0.9, 1.0, 0x55C93F, 0x2BBB0F, 0xA36246, false);
        add("nether_wastes", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("old_growth_birch_forest", 0.6, 0.6, 0x88BB67, 0x6BA941, 0xA37246, false);
        add("old_growth_pine_taiga", 0.3, 0.8, 0x86B87F, 0x68A55F, 0x9C754D, false);
        add("old_growth_spruce_taiga", 0.25, 0.8, 0x86B783, 0x68A464, 0x9A764F, false);
        add("pale_garden", 0.7, 0.8, 0x778272, 0x878D76, 0xA36D46, true);
        add("plains", 0.8, 0.4, 0x91BD59, 0x77AB2F, 0xA37546, false);
        add("river", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("savanna", 1.2, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("savanna_plateau", 1.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("small_end_islands", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("snowy_beach", 0.05, 0.3, 0x83B593, 0x64A278, 0x917958, false);
        add("snowy_plains", 0.0, 0.5, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("snowy_slopes", -0.3, 0.9, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("snowy_taiga", -0.5, 0.4, 0x80B497, 0x60A17B, 0x8F7A5A, false);
        add("soul_sand_valley", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("sparse_jungle", 0.95, 0.8, 0x64C73F, 0x3EB80F, 0xA36646, false);
        add("stony_peaks", 1.0, 0.3, 0x9BBD4B, 0x82AC1E, 0xA37946, false);
        add("stony_shore", 0.2, 0.3, 0x8AB689, 0x6DA36B, 0x967753, false);
        add("sunflower_plains", 0.8, 0.4, 0x91BD59, 0x77AB2F, 0xA37546, false);
        add("swamp", 0.8, 0.9, 0x6A7039, 0x6A7039, 0xA36946, true);
        add("taiga", 0.25, 0.8, 0x86B783, 0x68A464, 0x9A764F, false);
        add("the_end", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("the_void", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("warm_ocean", 0.5, 0.5, 0x8EB971, 0x71A74E, 0xA17448, false);
        add("warped_forest", 2.0, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("windswept_forest", 0.2, 0.3, 0x8AB689, 0x6DA36B, 0x967753, false);
        add("windswept_gravelly_hills", 0.2, 0.3, 0x8AB689, 0x6DA36B, 0x967753, false);
        add("windswept_hills", 0.2, 0.3, 0x8AB689, 0x6DA36B, 0x967753, false);
        add("windswept_savanna", 1.1, 0.0, 0xBFB755, 0xAEA42A, 0xA38046, false);
        add("wooded_badlands", 2.0, 0.0, 0x90814D, 0x9E814D, 0xA38046, true);
    }

    private Biomes() {
    }

    private static void add(String name, double temperature, double downfall, int grass, int foliage, int dry,
                            boolean special) {
        BIOMES.put("minecraft:" + name, new Biome(temperature, downfall, grass, foliage, dry, special));
    }

    /**
     * The biomes shown as dots on the color map.
     */
    public static List<String> mapped() {
        return MAPPED;
    }

    /**
     * The biomes whose grass or foliage is not what the color map gives at their climate: swamps, badlands, cherry grove
     * and the like.
     */
    public static List<String> special() {
        return BIOMES.entrySet().stream().filter(entry -> entry.getValue().special()).map(Map.Entry::getKey).toList();
    }

    /**
     * Where a biome's climate sits on the color map, as {x, y} from 0 to 1: x grows with cold, y with dryness.
     */
    public static double[] position(String name) {
        Biome climate = biome(name);
        double t = Math.clamp(climate.temperature(), 0, 1);
        return new double[]{1 - t, 1 - Math.clamp(climate.downfall(), 0, 1) * t};
    }

    /**
     * The biome drawn on the color map nearest a spot on it.
     *
     * @param x Cold, 0 to 1.
     * @param y Dryness, 0 to 1.
     */
    public static String nearest(double x, double y) {
        String best = PLAINS;
        double least = Double.MAX_VALUE;
        for (String name : MAPPED) {
            double[] at = position(name);
            double distance = Math.hypot(at[0] - x, at[1] - y);
            if (distance < least) {
                least = distance;
                best = name;
            }
        }
        return best;
    }

    /**
     * A biome name with its namespace, in lower case; null for no name.
     */
    public static String normalize(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String lower = name.strip().toLowerCase(Locale.ROOT);
        return lower.contains(":") ? lower : "minecraft:" + lower;
    }

    /**
     * Every biome the game ships with, by name with its namespace, in alphabetical order.
     */
    public static List<String> names() {
        return List.copyOf(BIOMES.keySet());
    }

    /**
     * Whether the game ships with a biome of this name.
     */
    public static boolean known(String name) {
        return BIOMES.containsKey(normalize(name));
    }

    /**
     * A biome's climate; a missing or unknown biome, such as one a data pack adds, has plains' climate.
     */
    public static Biome biome(String name) {
        return BIOMES.getOrDefault(normalize(name), BIOMES.get(PLAINS));
    }

    /**
     * One biome.
     *
     * @param temperature Biome temperature.
     * @param downfall    Biome downfall.
     * @param grass       Grass color, as 0xRRGGBB.
     * @param foliage     Leaf and vine color.
     * @param dry         Dry foliage color.
     * @param special     Whether its grass or foliage differs from what the color map gives at its climate.
     */
    public record Biome(double temperature, double downfall, int grass, int foliage, int dry, boolean special) {
    }
}
