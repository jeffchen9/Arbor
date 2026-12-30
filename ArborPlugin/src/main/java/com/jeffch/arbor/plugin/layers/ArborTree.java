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

package com.jeffch.arbor.plugin.layers;

import com.jeffch.arbor.plugin.layers.exporters.ArborTreeExporter;
import com.jeffch.arbor.preset.PresetLoader;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.scene.DeadTreeSettings;
import com.jeffch.arbor.scene.Woodland;
import org.jspecify.annotations.Nullable;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.Platform;
import org.pepsoft.worldpainter.exporting.LayerExporter;
import org.pepsoft.worldpainter.layers.CustomLayer;
import org.pepsoft.worldpainter.layers.exporters.ExporterSettings;

import java.io.Serial;
import java.io.Serializable;
import java.nio.file.Path;
import java.util.List;

/**
 * A layer that paints Arbor trees. It holds its settings; {@link ArborTreeExporter} grows the trees.
 *
 * <p>The class is saved in .world files, so changes to it must stay compatible. Its simple name also appears in
 * WorldPainter's "Add a ... layer" menu item.
 */
public final class ArborTree extends CustomLayer {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final int DEFAULT_BUSH_DENSITY = (int) Woodland.DEFAULT_BUSH_DENSITY;
    private static final int DEFAULT_CACTUS_DENSITY = 15;

    private List<Design> designs = List.of();
    private Forest forest = Forest.DEFAULTS;
    /**
     * Whether the designs' biomes are ignored. A layer saved before this existed reads it back as false, so they apply.
     */
    private boolean keepBiomes;
    /**
     * Whether every design is grown in survival mode, whatever mode it was saved in.
     */
    private boolean survival;
    /**
     * Whether trunks are grown with a plain base, without flare or roots. Stored this way round so that layers saved
     * before the choice existed keep their flare.
     */
    private boolean plainBase;
    /**
     * How much snow lies on the trees where the Frost layer is, from 0 to 1.
     */
    private double snow;
    /**
     * Moss, fungus and lichen on the trees. A layer saved before they existed reads them back as null.
     */
    private @Nullable Growth moss;
    private @Nullable Growth fungus;
    private @Nullable Growth lichen;
    /**
     * Percentage of trees with any fungus or lichen when the layer sets it. A layer saved before they existed reads them
     * back as null.
     */
    private @Nullable Integer fungusTrees;
    private @Nullable Integer lichenTrees;
    /**
     * Dead trees. A layer saved before they existed reads them back as null.
     */
    private @Nullable DeadTrees deadTrees;
    /**
     * Bushes per 1000 blocks of ground painted fully, shared between the bush designs by their shares.
     */
    private int bushDensity = DEFAULT_BUSH_DENSITY;
    /**
     * Cacti per 1000 blocks of ground painted fully, shared between the cactus designs by their shares.
     */
    private int cactusDensity = DEFAULT_CACTUS_DENSITY;

    public ArborTree(String name, Object paint) {
        super(name, "Arbor procedural trees", DataSize.NIBBLE, 50, paint);
    }

    /**
     * A design's text read as Arbor reads a design file.
     *
     * @param file Named in errors.
     */
    public static SpeciesPreset preset(Path file, String json) {
        return PresetLoader.parse(file, PresetLoader.parseText(file, json), null);
    }

    @Override
    public Class<? extends LayerExporter> getExporterType() {
        return ArborTreeExporter.class;
    }

    @Override
    public LayerExporter getExporter(Dimension dimension, Platform platform, ExporterSettings settings) {
        return new ArborTreeExporter(dimension, platform, settings, this);
    }

    public List<Design> getDesigns() {
        return designs;
    }

    public void setDesigns(List<Design> designs) {
        this.designs = List.copyOf(designs);
    }

    public Forest getForest() {
        // A layer saved before a setting existed reads it back as 0.
        Forest f = forest;
        return f.slopeStart() > 0 && f.density() > 0 ? f : new Forest(f.crownShyness(), f.shade(), f.windStrength(),
                f.windDirection(), f.gust(), f.sunPull(), f.sunDirection(), f.sunHeight(),
                f.slopeStart() > 0 ? f.slopeStart() : Forest.DEFAULT_SLOPE_START,
                f.density() > 0 ? f.density() : Forest.DEFAULT_DENSITY);
    }

    public void setForest(Forest forest) {
        this.forest = forest;
    }

    public boolean isKeepBiomes() {
        return keepBiomes;
    }

    public void setKeepBiomes(boolean keepBiomes) {
        this.keepBiomes = keepBiomes;
    }

    public boolean isRootFlare() {
        return !plainBase;
    }

    public void setRootFlare(boolean rootFlare) {
        plainBase = !rootFlare;
    }

    public boolean isSurvival() {
        return survival;
    }

    public void setSurvival(boolean survival) {
        this.survival = survival;
    }

    public double getSnow() {
        return snow;
    }

    public void setSnow(double snow) {
        this.snow = snow;
    }

    public Growth getMoss() {
        return moss != null ? moss : new Growth(GrowthMode.DESIGN, 0.2);
    }

    public void setMoss(Growth moss) {
        this.moss = moss;
    }

    public Growth getFungus() {
        return fungus != null ? fungus : new Growth(GrowthMode.DESIGN, 0.06);
    }

    public void setFungus(Growth fungus) {
        this.fungus = fungus;
    }

    public int getFungusTrees() {
        return fungusTrees != null ? fungusTrees : 100;
    }

    public void setFungusTrees(int fungusTrees) {
        this.fungusTrees = fungusTrees;
    }

    public Growth getLichen() {
        return lichen != null ? lichen : new Growth(GrowthMode.DESIGN, 0.12);
    }

    public void setLichen(Growth lichen) {
        this.lichen = lichen;
    }

    public int getLichenTrees() {
        return lichenTrees != null ? lichenTrees : 100;
    }

    public void setLichenTrees(int lichenTrees) {
        this.lichenTrees = lichenTrees;
    }

    public DeadTrees getDeadTrees() {
        return deadTrees != null ? deadTrees : DeadTrees.NONE;
    }

    public void setDeadTrees(DeadTrees deadTrees) {
        this.deadTrees = deadTrees;
    }

    public int getBushDensity() {
        // A layer saved before this existed reads it back as 0.
        return bushDensity > 0 ? bushDensity : DEFAULT_BUSH_DENSITY;
    }

    public void setBushDensity(int bushDensity) {
        this.bushDensity = bushDensity;
    }

    public int getCactusDensity() {
        // A layer saved before this existed reads it back as 0.
        return cactusDensity > 0 ? cactusDensity : DEFAULT_CACTUS_DENSITY;
    }

    public void setCactusDensity(int cactusDensity) {
        this.cactusDensity = cactusDensity;
    }

    /**
     * A copy that grows the same trees, which depend on the ID. {@link #clone()} gives the copy a new one.
     */
    public ArborTree copyWithSameId() {
        ArborTree copy = (ArborTree) clone();
        copy.id = id;
        return copy;
    }

    @Override
    public void setName(String name) {
        super.setName(name);
    }

    /**
     * One tree design the layer can plant.
     *
     * @param file  Where the design was read from, for reloading it.
     * @param json  The layer's own copy of the design, so the .world file does not depend on the file.
     * @param share Weight against the other designs of its kind, trees, bushes or cacti; 2 next to 1 is picked twice as often.
     * @param sprawl For a bush, how far it spreads as a percentage of what the design says. Trees ignore it.
     */
    public record Design(String file, String json, int share, int sprawl) implements Serializable {
        public Design {
            // A layer saved before this existed reads it back as 0.
            sprawl = sprawl == 0 ? 100 : sprawl;
        }
    }

    /**
     * Which trees get moss, fungus or lichen. The names are saved in .world files.
     */
    public enum GrowthMode {
        DESIGN("Use each design's setting"), NONE("None"), EVERYWHERE("Use this layer's setting");

        private final String label;

        GrowthMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * One of moss, fungus and lichen over the whole layer.
     *
     * @param amount How much of the wood it covers in half light, from 0 to 1, when the layer sets it.
     */
    public record Growth(GrowthMode mode, double amount) implements Serializable {
    }

    /**
     * How some of the layer's trees are dead. The shares are percentages, the four kinds are weights against each other, and
     * the rest go from 0 to 1. {@link DeadTreeSettings} says what each does.
     */
    public record DeadTrees(int share, double branchesOnGround, double growth, int standing, int snapped, int uprooted,
                            int stump, int leaning, int highestBreak, double trunkBreakage, double branchBreakage,
                            int leafy, double deadBushes) implements Serializable {
        public static final int DEFAULT_SHARE = 10;
        public static final DeadTrees NONE = new DeadTrees(0, 0.4, 0.35, 30, 35, 20, 15, 15, 40, 0.3, 0.6, 10, 0.25);

        /**
         * @param leaves Whether any may keep leaves, which need a biome of their own.
         */
        public DeadTreeSettings settings(boolean leaves) {
            boolean kinds = standing + snapped + uprooted + stump > 0;
            return new DeadTreeSettings(share / 100.0, branchesOnGround, growth, kinds ? standing : 1, snapped, uprooted,
                    stump, leaning / 100.0, highestBreak / 100.0, trunkBreakage, branchBreakage,
                    leaves ? leafy / 100.0 : 0, deadBushes);
        }
    }

    /**
     * The settings that apply to the whole layer, meaning the same as in the editor's sample scene.
     *
     * @param slopeStart Steepness in degrees at which trunks start to lean with the ground; the lean fades in over 5
     *                   degrees either side of it.
     * @param density    Trees per 1000 blocks of ground painted fully, shared between the tree designs by their shares.
     */
    public record Forest(double crownShyness, double shade, double windStrength, int windDirection, double gust,
                         double sunPull, int sunDirection, int sunHeight, int slopeStart, int density)
            implements Serializable {
        public static final int DEFAULT_SLOPE_START = 15;
        public static final int DEFAULT_DENSITY = 40;
        public static final Forest DEFAULTS = new Forest(0.5, 0.5, 0, 0, 0, 1, 90, 60, DEFAULT_SLOPE_START,
                DEFAULT_DENSITY);
    }
}
