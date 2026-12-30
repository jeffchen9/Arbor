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

import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.GroundPlane;
import com.jeffch.arbor.scene.SceneSettings;
import com.jeffch.arbor.shape.ShapeClass;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;

/**
 * User-controlled viewer settings.
 */
public final class ViewerState {
    /**
     * Leaves and plants: thin enough to let light through, and hidden together by "Wood only".
     */
    public static final Set<ShapeClass> FOLIAGE = EnumSet.of(ShapeClass.LEAVES, ShapeClass.PLANT,
            ShapeClass.DEAD_BUSH, ShapeClass.SAPLING);
    /**
     * The environment settings, in the Environment tab's order.
     */
    public static final List<Setting> ENVIRONMENT = List.of(
            new Setting("Wind strength", "--wind", "wind_strength", 0, 0.3, 0,
                    state -> state.windStrength, (state, value) -> state.windStrength = value),
            new Setting("Wind direction", "--wind-direction", "wind_direction", 0, 360, 0,
                    state -> state.windDegrees, (state, value) -> state.windDegrees = value),
            new Setting("Gust", "--gust", "gust", 0, 1, 0.3,
                    state -> state.gust, (state, value) -> state.gust = value),
            new Setting("Sun pull", "--sun", "sun_pull", 0, 3, 1,
                    state -> state.sunPull, (state, value) -> state.sunPull = value),
            new Setting("Slope", "--slope", "slope_degrees", 0, GroundPlane.MAX_DEGREES, 0,
                    state -> state.slopeDegrees, (state, value) -> state.slopeDegrees = value),
            new Setting("Slope direction", "--slope-direction", "slope_direction", 0, 360, 0,
                    state -> state.slopeDirection, (state, value) -> state.slopeDirection = value));
    /**
     * The forest scene's default settings.
     */
    private static final SceneSettings SCENE_DEFAULTS = SceneSettings.defaults(0);
    /**
     * The forest scene's own settings, in the Environment tab's order; calm is each one's default. The scene takes its
     * slope, wind and sun pull from {@link #ENVIRONMENT}.
     */
    public static final List<Setting> SCENE = List.of(
            new Setting("Tree density", "--scene-density", "scene_density", 0, SceneSettings.MAX_DENSITY,
                    SCENE_DEFAULTS.treeDensity(), state -> state.sceneDensity,
                    (state, value) -> state.sceneDensity = value),
            new Setting("Terrain roughness", "--scene-roughness", "scene_roughness", 0, 12, SCENE_DEFAULTS.roughness(),
                    state -> state.sceneRoughness, (state, value) -> state.sceneRoughness = value),
            new Setting("Crown shyness", "--scene-shyness", "scene_shyness", 0, 1, SCENE_DEFAULTS.crownShyness(),
                    state -> state.sceneShyness, (state, value) -> state.sceneShyness = value),
            new Setting("Shade", "--scene-shade", "scene_shade", 0, 1, SCENE_DEFAULTS.shade(),
                    state -> state.sceneShade, (state, value) -> state.sceneShade = value),
            new Setting("Sun direction", "--scene-sun-heading", "scene_sun_heading", 0, 360, SCENE_DEFAULTS.sunHeading(),
                    state -> state.sceneSunHeading, (state, value) -> state.sceneSunHeading = value),
            new Setting("Sun height", "--scene-sun-height", "scene_sun_height", 5, 90, SCENE_DEFAULTS.sunElevation(),
                    state -> state.sceneSunHeight, (state, value) -> state.sceneSunHeight = value));
    public final long seed;
    private final Set<ShapeClass> visible = EnumSet.allOf(ShapeClass.class);
    public boolean showDensity;
    public boolean showVoxelGrid;
    public Mode mode = Mode.VOXELS;
    public boolean useTextures = true;
    /**
     * Whether plants stand a little off their block centre, as Minecraft draws them.
     */
    public boolean blockOffsets = true;
    public boolean showForces = true;
    public boolean showEnvelope;
    public boolean showGround = true;
    /**
     * Whether the background is cleared to nothing, for a transparent picture.
     */
    public boolean transparentBackground;
    public boolean realisticLighting;
    public float densityThreshold = 0.05f;
    public float densityOpacity = 1.2f;
    public LeafView leafView = LeafView.DIM;
    /**
     * Wind over the previewed tree, as bend per block like a preset's own wind force; 0 is calm and keeps the preset's
     * own wind.
     */
    public double windStrength;
    /**
     * Direction the wind blows toward, seen from above: 0 is +x, 90 is +z.
     */
    public double windDegrees;
    /**
     * How much gusts raise and lower the wind, from 0 to 1.
     */
    public double gust = 0.3;
    /**
     * Multiplier on the pull of the design's sun force; 1 keeps it as designed.
     */
    public double sunPull = 1;
    /**
     * Angle of the ground from horizontal; 0 keeps the design's own ground.
     */
    public double slopeDegrees;
    /**
     * Direction the sloped ground faces, which is downhill, seen from above as for the wind: 0 faces +x, so the ground
     * falls toward +x and rises toward -x.
     */
    public double slopeDirection;
    /**
     * Trees per 1000 blocks of ground in the forest scene.
     */
    public double sceneDensity = SCENE_DEFAULTS.treeDensity();
    /**
     * Height in blocks of the forest scene's hills over its slope.
     */
    public double sceneRoughness = SCENE_DEFAULTS.roughness();
    /**
     * How hard neighbouring crowns in the forest scene keep clear of each other, from 0 to 1.
     */
    public double sceneShyness = SCENE_DEFAULTS.crownShyness();
    /**
     * How strongly shade thins the forest scene's trees, from 0 to 1.
     */
    public double sceneShade = SCENE_DEFAULTS.shade();
    /**
     * Direction toward the forest scene's sun, seen from above as for the wind.
     */
    public double sceneSunHeading = SCENE_DEFAULTS.sunHeading();
    /**
     * Angle of the forest scene's sun above the horizon, in degrees.
     */
    public double sceneSunHeight = SCENE_DEFAULTS.sunElevation();
    /**
     * Seed of the forest scene's terrain, tree positions and trees.
     */
    public long sceneSeed;

    /**
     * @param seed Tree seed; the forest scene starts on it too.
     */
    public ViewerState(long seed) {
        this.seed = seed;
        sceneSeed = seed;
    }

    /**
     * The forest scene these settings describe: its own settings, with the slope, wind and sun pull of the environment
     * settings. Grow it from the design as written, not one the environment has bent already.
     */
    public SceneSettings sceneSettings() {
        return new SceneSettings(sceneSeed, SceneSettings.DEFAULT_SIZE, slopeDegrees, slopeDirection, sceneRoughness,
                sceneDensity, environment().wind(), sunPull, sceneSunHeading, sceneSunHeight, sceneShyness, sceneShade);
    }

    /**
     * Sets forest scene settings by their command line options; settings not named keep their values.
     *
     * @param byOption Value of each option given.
     */
    public void setScene(Map<String, Double> byOption) {
        for (Setting setting : SCENE) {
            Double value = byOption.get(setting.option());
            if (value != null) {
                setting.set().accept(this, value);
            }
        }
    }

    /**
     * The surroundings the previewed tree grows in. Calm wind and flat ground are left unset, so a design's own wind and
     * ground stay as written; the defaults give {@link Environment#NONE}.
     */
    public Environment environment() {
        Environment.Wind wind = windStrength == 0 ? null : new Environment.Wind(windDegrees, windStrength, gust);
        GroundPlane ground = null;
        if (slopeDegrees != 0) {
            double tilt = StrictMath.toRadians(slopeDegrees);
            double facing = StrictMath.toRadians(slopeDirection);
            ground = new GroundPlane(new Vector3d(StrictMath.sin(tilt) * StrictMath.cos(facing), StrictMath.cos(tilt),
                    StrictMath.sin(tilt) * StrictMath.sin(facing)));
        }
        return new Environment(wind, sunPull, ground);
    }

    /**
     * Sets environment settings by their command line options; settings not named keep their values.
     *
     * @param byOption Value of each option given.
     */
    public void setEnvironment(Map<String, Double> byOption) {
        for (Setting setting : ENVIRONMENT) {
            Double value = byOption.get(setting.option());
            if (value != null) {
                setting.set().accept(this, value);
            }
        }
    }

    /**
     * Back to a calm day on open, flat ground.
     */
    public void resetEnvironment() {
        ENVIRONMENT.forEach(setting -> setting.set().accept(this, setting.calm()));
    }

    /**
     * Every mode but Branches has blocks; in split view they fill the right half.
     */
    public boolean drawsShapes() {
        return mode != Mode.BRANCHES;
    }

    public boolean drawsVoxelGrid() {
        return drawsShapes() && showVoxelGrid;
    }

    /**
     * Whether a single, unsplit view draws the branch lines.
     */
    public boolean drawsSkeleton() {
        return mode == Mode.BRANCHES || mode == Mode.BOTH;
    }

    public boolean isVisible(ShapeClass shapeClass) {
        return visible.contains(shapeClass);
    }

    /**
     * Shows or hides one shape class.
     *
     * @param shapeClass Shape class.
     * @param show       Whether to show it.
     */
    public void setVisible(ShapeClass shapeClass, boolean show) {
        if (show) {
            visible.add(shapeClass);
        } else {
            visible.remove(shapeClass);
        }
    }

    /**
     * What the view draws: blocks, branch lines, the lines over the blocks, or the two side by side.
     */
    public enum Mode {VOXELS, BRANCHES, BOTH, SPLIT}

    /**
     * How the leaf density cloud shows which leaves belong to the branch level being edited: not at all, only those
     * leaves, those leaves with the rest faded, or every leaf set tinted like its branch level.
     */
    public enum LeafView {NORMAL, ISOLATE, DIM, COLORS}

    /**
     * One environment setting: how the Environment tab, the command line and the MCP server name it, its range and calm
     * value, and the field it sets.
     *
     * @param label     Name in the Environment tab.
     * @param option    Command line option.
     * @param parameter MCP parameter.
     * @param min       Lowest value.
     * @param max       Highest value.
     * @param calm      Value on a calm day on open, flat ground.
     * @param get       Reads the field.
     * @param set       Sets the field.
     */
    public record Setting(String label, String option, String parameter, double min, double max, double calm,
                          ToDoubleFunction<ViewerState> get, ObjDoubleConsumer<ViewerState> set) {
        /**
         * The value, refused with its name and range when it is out of range.
         *
         * @param name  The setting's name in the message.
         * @param value The value.
         */
        public double check(String name, double value) {
            return ViewerOptions.leafSetting(name, value, new double[]{min, max});
        }
    }
}
