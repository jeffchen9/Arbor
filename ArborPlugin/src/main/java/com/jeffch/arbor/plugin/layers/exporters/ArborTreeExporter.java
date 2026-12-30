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

package com.jeffch.arbor.plugin.layers.exporters;

import com.jeffch.arbor.plugin.layers.ArborTree;
import com.jeffch.arbor.preset.DecoratorSettings;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.scene.Obstacles;
import com.jeffch.arbor.scene.SnowCover;
import com.jeffch.arbor.scene.Woodland;
import org.jspecify.annotations.Nullable;
import org.pepsoft.minecraft.Chunk;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.Platform;
import org.pepsoft.worldpainter.Tile;
import org.pepsoft.worldpainter.exporting.*;
import org.pepsoft.worldpainter.layers.FloodWithLava;
import org.pepsoft.worldpainter.layers.Frost;
import org.pepsoft.worldpainter.layers.exporters.ExporterSettings;
import org.pepsoft.worldpainter.layers.exporters.FrostExporter;
import org.pepsoft.worldpainter.layers.exporters.WPObjectExporter;

import javax.vecmath.Point3i;
import java.awt.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

import static org.pepsoft.worldpainter.Platform.Capability.NAMED_BIOMES;
import static org.pepsoft.worldpainter.Platform.Capability.NAME_BASED;
import static org.pepsoft.worldpainter.exporting.SecondPassLayerExporter.Stage.ADD_FEATURES;

/**
 * Grows the Arbor tree layer's trees into one region at a time. Each region writes every tree that reaches into it,
 * only within its own borders, so no fixups are needed.
 *
 * <p>Trees lean with the slope, wind and sun, keep clear of neighbouring crowns, and lose leaves that shade starves.
 */
public final class ArborTreeExporter extends AbstractLayerExporter<ArborTree>
        implements FirstPassLayerExporter, SecondPassLayerExporter, IncidentalLayerExporter {
    public ArborTreeExporter(Dimension dimension, Platform platform, ExporterSettings settings, ArborTree layer) {
        super(dimension, platform, settings, layer);
    }

    private static boolean fitsIn(Woodland.Tree tree, Rectangle area) {
        for (Woodland.Block block : tree.blocks()) {
            if (!area.contains(tree.x() + block.x(), tree.z() + block.z())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Puts one bush column or cactus into the world if there is room for all of it.
     */
    static void placeIfClear(MinecraftWorld world, Dimension dimension, Platform platform, Woodland.Tree grown) {
        if (Room.clear(world, grown)) {
            Woodland.Tree column = Room.inWater(world, dimension, grown, true);
            if (column.blocks().isEmpty()) {
                return;
            }
            Room.removeSplitPlants(world, column);
            WPObjectExporter.renderObject(world, dimension, platform, new ArborObject(column), column.x(), column.z(),
                    column.base());
            TreeBiome.apply(world, column);
        }
    }

    /**
     * The cacti that have a block where the tree has one.
     */
    private static List<PackedTree> cactiIn(Woodland.Tree tree, List<Woodland.Tree> cacti) {
        Set<List<Integer>> taken = new HashSet<>();
        tree.blocks().forEach(block -> taken.add(at(tree, block)));
        return cacti.stream().filter(cactus -> cactus.blocks().stream().anyMatch(block -> taken.contains(at(cactus, block))))
                .map(PackedTree::of).toList();
    }

    private static List<Integer> at(Woodland.Tree tree, Woodland.Block block) {
        return List.of(tree.x() + block.x(), tree.base() + block.y(), tree.z() + block.z());
    }

    private static int overhang(Woodland.Tree tree) {
        return tree.blocks().stream().mapToInt(block -> Math.max(Math.abs(block.x()), Math.abs(block.z()))).max().orElse(0);
    }

    /**
     * The bush columns that have a block where the tree has one.
     */
    private static List<PackedTree> bushesIn(Woodland.Tree tree, Map<Point, Woodland.Tree> bushes) {
        Set<Woodland.Tree> met = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Woodland.Block block : tree.blocks()) {
            Woodland.Tree column = bushes.get(new Point(tree.x() + block.x(), tree.z() + block.z()));
            if (column != null && column.blocks().stream()
                    .anyMatch(own -> column.base() + own.y() == tree.base() + block.y())) {
                met.add(column);
            }
        }
        return met.stream().map(PackedTree::of).toList();
    }

    @Override
    public void render(Tile tile, Chunk chunk) {
        // Trees cross chunk borders, so they are all placed in the second pass.
    }

    @Override
    public Set<Stage> getStages() {
        return EnumSet.of(ADD_FEATURES);
    }

    @Override
    public @Nullable List<Fixup> addFeatures(Rectangle area, Rectangle exportedArea, MinecraftWorld minecraftWorld) {
        if (layer.getDesigns().isEmpty()) {
            return null;
        }
        if (!platform.capabilities.contains(NAME_BASED)) {
            throw new IllegalStateException("The Arbor layer \"" + layer.getName()
                    + "\" needs a map format with named blocks (Minecraft 1.13 or later), not " + platform.displayName);
        }
        // The world written to may be lower than the dimension, as the layer editor's preview is.
        // Worlds before Minecraft 1.18 cannot hold them, and the layer editor's preview is always 1.17.
        boolean keepBiomes = layer.isKeepBiomes() || !platform.capabilities.contains(NAMED_BIOMES);
        Columns ground = new Columns(exportedArea, this::readGround);
        Columns paint = new Columns(exportedArea, (x, y) -> dimension.getLayerValueAt(layer, x, y));
        Woodland woodland = woodland(false, keepBiomes, ground, paint);
        int top = Math.min(maxHeight, minecraftWorld.getMaxHeight());
        // Looked at before the first tree is placed, so the layer's own trees do not shade each other a second time.
        Obstacles world = layer.getForest().shade() > 0 || layer.getDeadTrees().share() > 0
                ? new RegionBlocks(minecraftWorld, dimension, exportedArea,
                // Without shade, only a log asks what is there, and only just above the ground.
                layer.getForest().shade() > 0 ? woodland.tallest() + 8 : Woodland.HIGHEST_REST + 1, top) : null;
        // Whether there is room depends on both sides of the border, so these wait for them, as WorldPainter's own
        // objects do.
        List<PackedTree> waiting = new ArrayList<>();
        List<PackedTree> waitingSnows = new ArrayList<>();
        int[] overhang = new int[1];
        // Roots go in after every trunk, so one tree's roots never cost a neighbour its place.
        List<Woodland.Tree> planted = Collections.synchronizedList(new ArrayList<>());
        List<Woodland.Tree> logs = new ArrayList<>();
        // What fell comes right after what stands on the same spot, and is not there without it.
        Set<Point> refused = new HashSet<>();
        List<Woodland.Tree> snows = Collections.synchronizedList(new ArrayList<>());
        woodland.grow(exportedArea, top, world, grown -> {
            Woodland.Tree planned = keepBiomes ? grown.withoutBiome() : grown;
            if (planned.fallen()) {
                if (!refused.contains(new Point(planned.x(), planned.z()))) {
                    logs.add(Room.withSoil(minecraftWorld, dimension, planned));
                }
                return;
            }
            Woodland.Tree snow = snow(planned);
            if (!fitsIn(planned, exportedArea)) {
                waiting.add(PackedTree.of(planned));
                waitingSnows.add(PackedTree.of(snow));
                overhang[0] = Math.max(overhang[0], overhang(planned));
            } else if (Room.fits(minecraftWorld, dimension, planned)) {
                Room.removeSplitPlants(minecraftWorld, planned);
                Woodland.Tree tree = Room.inWater(minecraftWorld, dimension, planned, false);
                ArborObject.aboveRoots(tree).ifPresent(object -> WPObjectExporter.renderObject(minecraftWorld,
                        dimension, platform, object, tree.x(), tree.z(), tree.base()));
                planted.add(tree);
                snows.add(snow);
                TreeBiome.apply(minecraftWorld, tree);
            } else {
                refused.add(new Point(planned.x(), planned.z()));
            }
        });
        for (Woodland.Tree tree : planted) {
            Room.clearForRoots(minecraftWorld, tree, layer.isSurvival());
            ArborObject.roots(tree).ifPresent(roots -> WPObjectExporter.renderObject(minecraftWorld, dimension,
                    platform, roots, tree.x(), tree.z(), tree.base()));
        }
        // What fell lies between the standing trees, so it comes once they are all there.
        for (Woodland.Tree log : logs) {
            Woodland.Tree snow = snow(log);
            if (!fitsIn(log, exportedArea)) {
                waiting.add(PackedTree.of(log));
                waitingSnows.add(PackedTree.of(snow));
                overhang[0] = Math.max(overhang[0], overhang(log));
            } else if (Room.fitsFallen(minecraftWorld, dimension, log)) {
                Room.clearForFallen(minecraftWorld, dimension, log);
                Room.removeSplitPlants(minecraftWorld, log);
                Woodland.Tree tree = Room.inWater(minecraftWorld, dimension, log, false);
                ArborObject.aboveRoots(tree).ifPresent(object -> WPObjectExporter.renderObject(minecraftWorld,
                        dimension, platform, object, tree.x(), tree.z(), tree.base()));
                snows.add(snow);
                TreeBiome.apply(minecraftWorld, tree);
            }
        }
        // Cacti go where the trees left room. As with bushes, those just over the border are only for the waiting trees.
        int waitingTrees = waiting.size();
        List<Woodland.Tree> cacti = new ArrayList<>();
        Rectangle around = new Rectangle(exportedArea);
        around.grow(overhang[0], overhang[0]);
        woodland(true, keepBiomes, ground, paint).grow(around, top, grown -> {
            Woodland.Tree cactus = keepBiomes ? grown.withoutBiome() : grown;
            if (waitingTrees > 0) {
                cacti.add(cactus);
            }
            if (!exportedArea.contains(cactus.x(), cactus.z())) {
                return;
            }
            if (!fitsIn(cactus, exportedArea)) {
                waiting.add(PackedTree.of(cactus));
                waitingSnows.add(PackedTree.of(new Woodland.Tree(cactus.x(), cactus.base(), cactus.z(), List.of())));
                overhang[0] = Math.max(overhang[0], overhang(cactus));
            } else if (Room.fitsCactus(minecraftWorld, dimension, cactus)) {
                Room.removeSplitPlants(minecraftWorld, cactus);
                WPObjectExporter.renderObject(minecraftWorld, dimension, platform, new ArborObject(cactus), cactus.x(),
                        cactus.z(), cactus.base());
                TreeBiome.apply(minecraftWorld, cactus);
            }
        });
        // Bushes fill in around the trees, one column at a time, taking the place of grass and ground cover. Those just
        // over the border are only for the waiting trees, which have to go in before them too.
        Map<Point, Woodland.Tree> bushes = new HashMap<>();
        Rectangle reached = new Rectangle(exportedArea);
        reached.grow(overhang[0], overhang[0]);
        woodland.growBushes(reached, top, layer.getBushDensity(), grown -> {
            Woodland.Tree column = keepBiomes ? grown.withoutBiome() : grown;
            if (!waiting.isEmpty()) {
                bushes.put(new Point(column.x(), column.z()), column);
            }
            if (exportedArea.contains(column.x(), column.z())) {
                placeIfClear(minecraftWorld, dimension, platform, column);
            }
        });
        if (layer.isSurvival()) {
            // A bush's plants do not last on a root either.
            planted.forEach(tree -> Room.clearForRoots(minecraftWorld, tree, true));
        }
        List<Fixup> fixups = new ArrayList<>();
        for (int i = 0; i < waiting.size(); i++) {
            Woodland.Tree tree = waiting.get(i).unpack();
            List<PackedTree> inTheWay = new ArrayList<>(bushesIn(tree, bushes));
            if (i < waitingTrees) {
                inTheWay.addAll(cactiIn(tree, cacti));
            }
            fixups.add(new ArborFixup(waiting.get(i), waitingSnows.get(i), inTheWay, layer.isSurvival(),
                    i >= waitingTrees));
        }
        FrostExporter frost = new FrostExporter(dimension, platform, dimension.getLayerSettings(Frost.INSTANCE));
        for (Woodland.Tree snow : snows) {
            Snowfall.frostBeneath(minecraftWorld, snow, frost);
            Snowfall.place(minecraftWorld, snow);
        }
        return fixups;
    }

    /**
     * The snow on a tree, which lies only where WorldPainter's Frost layer is.
     */
    private Woodland.Tree snow(Woodland.Tree tree) {
        if (layer.getSnow() == 0) {
            return new Woodland.Tree(tree.x(), tree.base(), tree.z(), List.of());
        }
        ExporterSettings frost = dimension.getLayerSettings(Frost.INSTANCE);
        boolean everywhere = frost != null && frost.isApplyEverywhere();
        return SnowCover.on(tree, layer.getSnow(), wind(),
                (x, z) -> everywhere || dimension.getBitLayerValueAt(Frost.INSTANCE, x, z));
    }

    private Environment.@Nullable Wind wind() {
        ArborTree.Forest forest = layer.getForest();
        return forest.windStrength() > 0 ? new Environment.Wind(forest.windDirection(), forest.windStrength(),
                forest.gust()) : null;
    }

    /**
     * The design's decorators with the layer's choice of moss, fungus and lichen.
     */
    private DecoratorSettings growths(DecoratorSettings own) {
        return own.withGrowths(
                switch (layer.getMoss().mode()) {
                    case DESIGN -> own.moss();
                    case NONE -> own.moss().off();
                    case EVERYWHERE -> own.moss().on(layer.getMoss().amount());
                }, growth(own.fungus(), layer.getFungus(), layer.getFungusTrees() / 100.0),
                growth(own.lichen(), layer.getLichen(), layer.getLichenTrees() / 100.0));
    }

    private static DecoratorSettings.Growth growth(DecoratorSettings.Growth own, ArborTree.Growth chosen,
                                                   double trees) {
        return switch (chosen.mode()) {
            case DESIGN -> own;
            case NONE -> own.off();
            case EVERYWHERE -> own.on(trees, chosen.amount());
        };
    }

    /**
     * @param cacti      Whether to plant the cactus designs, or all the others.
     * @param keepBiomes Whether the world's biomes stay, which leaves dead leaves without their color.
     */
    private Woodland woodland(boolean cacti, boolean keepBiomes, Columns ground, Columns paint) {
        List<Woodland.Design> designs = new ArrayList<>();
        for (ArborTree.Design design : layer.getDesigns()) {
            SpeciesPreset preset;
            try {
                preset = ArborTree.preset(Path.of(design.file()), design.json());
            } catch (RuntimeException e) {
                throw new IllegalStateException("The Arbor layer \"" + layer.getName() + "\" has a design that cannot "
                        + "be read: " + e.getMessage(), e);
            }
            preset.unpicked().ifPresent(message -> {
                throw new IllegalStateException("The Arbor layer \"" + layer.getName() + "\" cannot use "
                        + Path.of(design.file()).getFileName() + ": " + message);
            });
            if ((preset.tree().cactus() != null) != cacti) {
                continue;
            }
            if (!layer.isRootFlare()) {
                preset = preset.withoutFlares();
            }
            if (preset.tree().bush() != null) {
                preset = preset.withSprawl(design.sprawl() / 100.0);
            }
            preset = preset.withDecorators(growths(preset.decorators()));
            designs.add(new Woodland.Design(layer.isSurvival() ? preset.asSurvival() : preset, design.share()));
        }
        // Two layers on one map get different trees.
        long seed = dimension.getSeed() * 31 + layer.getId().hashCode();
        if (cacti) {
            // Nothing bends or thins a cactus, and another seed keeps them off the trees' own spots.
            return new Woodland(designs, seed + 1, Woodland.Climate.CALM, layer.getCactusDensity(),
                    (x, z) -> dimension.getWaterLevelAt(x, z) > dimension.getIntHeightAt(x, z) ? Woodland.NONE : ground.at(x, z),
                    paint::at);
        }
        ArborTree.Forest forest = layer.getForest();
        Woodland.Climate climate = new Woodland.Climate(wind(), forest.sunPull(), forest.sunDirection(), forest.sunHeight(),
                forest.crownShyness(), forest.shade(), forest.slopeStart());
        return new Woodland(designs, seed, climate, forest.density(), ground::at,
                paint::at, layer.getDeadTrees().settings(!keepBiomes));
    }

    /**
     * The terrain height of a column, or none where the map ends or lava covers the ground.
     */
    private int readGround(int x, int y) {
        int height = dimension.getIntHeightAt(x, y);
        return height == Integer.MIN_VALUE || dimension.getWaterLevelAt(x, y) > height
                && dimension.getBitLayerValueAt(FloodWithLava.INSTANCE, x, y) ? Woodland.NONE : height;
    }

    @Override
    public @Nullable Fixup apply(Point3i location, int intensity, Rectangle exportedArea, MinecraftWorld minecraftWorld) {
        return null; // Cave floors get no trees.
    }
}
