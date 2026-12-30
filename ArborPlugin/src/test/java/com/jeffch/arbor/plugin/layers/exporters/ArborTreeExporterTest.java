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
import com.jeffch.arbor.scene.Woodland;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.pepsoft.minecraft.Material;
import org.pepsoft.worldpainter.*;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.exporting.Fixup;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;
import org.pepsoft.worldpainter.layers.Frost;
import org.pepsoft.worldpainter.layers.LayerPreviewCreator;
import org.pepsoft.worldpainter.layers.exporters.FrostExporter;
import org.pepsoft.worldpainter.objects.MinecraftWorldObject;
import org.pepsoft.worldpainter.platforms.JavaExportSettings;

import java.awt.*;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.pepsoft.worldpainter.DefaultPlugin.JAVA_ANVIL_1_18;
import static org.pepsoft.worldpainter.platforms.JavaExportSettings.FloatMode.LEAVE_FLOATING;

/**
 * The exporter on a real WorldPainter dimension, without WorldPainter's window. The world it writes to is a map.
 */
class ArborTreeExporterTest {
    /**
     * How much the ground climbs per block toward +x.
     */
    private double rise;
    private double bumps;
    private final Set<List<Integer>> pit = new HashSet<>();
    private int waterLevel;
    private Material soil = Material.STONE;

    @BeforeAll
    static void startWorldPainter() throws Exception {
        // WorldPainter does this when it starts.
        org.pepsoft.worldpainter.plugins.WPPluginManager.initialise(null, null);
    }

    @Test
    void treesStandOnTheGroundOnlyInsideTheExportedArea() throws Exception {
        Rectangle exported = new Rectangle(16, 16, 48, 48);
        Result result = export(exported, new HashMap<>());
        Map<List<Integer>, Material> placed = result.placed();

        assertTrue(placed.entrySet().stream().anyMatch(block -> block.getKey().get(2) == 63
                && block.getValue().name.endsWith("_wood")), "a trunk on the ground");
        assertTrue(placed.keySet().stream().allMatch(at -> exported.contains(at.get(0), at.get(1))));
        assertTrue(placed.keySet().stream().allMatch(at -> at.get(2) > 62), "the ground is left alone");
        // A tree reaching past the border waits for its neighbour.
        assertFalse(result.fixups().isEmpty());
        assertTrue(result.fixups().stream().allMatch(fixup -> fixup instanceof ArborFixup));
    }

    @Test
    void aTrunkIsNotPlantedInRockButLeavesMayTouchIt() throws Exception {
        Map<List<Integer>, Material> rock = new HashMap<>();
        for (int x = 16; x < 40; x++) {
            for (int z = 16; z < 64; z++) {
                for (int y = 63; y <= 66; y++) {
                    rock.put(List.of(x, z, y), Material.STONE);
                }
            }
        }
        Map<List<Integer>, Material> placed = export(new Rectangle(16, 16, 48, 48), rock).placed();
        // Only the lowest three blocks must be clear: branches of a tree beside the rock may hang over it.
        assertTrue(placed.entrySet().stream().noneMatch(block -> block.getKey().get(0) < 40 && block.getKey().get(2) <= 65
                && block.getValue().name.endsWith("_wood")), "no trunk in the rock");
        assertTrue(placed.entrySet().stream().anyMatch(block -> block.getKey().get(0) >= 40
                && block.getValue().name.endsWith("_wood")), "trees beside it");
    }

    @Test
    void rootsGoIntoTheGroundUnlessSwitchedOff() throws Exception {
        for (boolean rootFlare : new boolean[]{true, false}) {
            Map<List<Integer>, Material> placed = export(new Rectangle(16, 16, 48, 48), new HashMap<>(),
                    "trees/english_oak.json", rootFlare).placed();
            assertEquals(rootFlare, placed.entrySet().stream().anyMatch(block -> block.getKey().get(2) <= 62
                    && block.getValue().name.endsWith("_wood")));
        }
    }

    @Test
    void rootsNeverCostATreeItsPlace() throws Exception {
        List<Set<List<Integer>>> trunks = new ArrayList<>();
        // One layer for both: a layer's random id seeds its forest.
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        for (int rootLength : new int[]{0, 3}) {
            String oak = Files.readString(Path.of("presets/trees/english_oak.json"))
                    .replace("\"rootLength\": 3", "\"rootLength\": " + rootLength);
            trunks.add(exportDesign(new Rectangle(16, 16, 48, 48), new HashMap<>(), layer, oak, true).placed().entrySet()
                    .stream().filter(block -> block.getKey().get(2) == 66 && block.getValue().name.endsWith("_wood"))
                    .map(Map.Entry::getKey).collect(Collectors.toSet()));
        }
        assertEquals(trunks.get(0), trunks.get(1));
    }

    @Test
    void treesOnTheBorderGoInBeforeTheBushesAroundThem() throws Exception {
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setBushDensity(200);
        List<ArborTree.Design> designs = new ArrayList<>();
        for (String design : new String[]{"trees/apple.json", "bushes/leafy_bush.json"}) {
            designs.add(new ArborTree.Design(design, Files.readString(Path.of("presets", design)), 100, 300));
        }
        layer.setDesigns(designs);
        layer.setRootFlare(false);
        Result result = exportLayer(new Rectangle(16, 16, 48, 48), new HashMap<>(), layer);
        Map<List<Integer>, Material> placed = result.placed();
        assertTrue(placed.values().stream().anyMatch(block -> block.name.endsWith("_fence")), "no bushes");

        Set<List<Integer>> before = trunks(placed);
        fixUp(result);
        Set<List<Integer>> amongBushes = trunks(placed);
        amongBushes.removeAll(before);
        placed.clear();
        fixUp(result);

        assertFalse(trunks(placed).isEmpty());
        assertEquals(trunks(placed), amongBushes);
    }

    @Test
    void cactiGrowWithTreesWhichKeepTheirPlacesOnTheBorder() throws Exception {
        List<Set<List<Integer>>> trunks = new ArrayList<>();
        // One layer for both: a layer's random id seeds its forest.
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setCactusDensity(100);
        for (List<String> kinds : List.of(List.of("trees/apple.json"), List.of("trees/apple.json", "cacti/cardon.json"))) {
            List<ArborTree.Design> designs = new ArrayList<>();
            for (String design : kinds) {
                designs.add(new ArborTree.Design(design, Files.readString(Path.of("presets", design)), 100, 100));
            }
            layer.setDesigns(designs);
            layer.setRootFlare(false);
            Result result = exportLayer(new Rectangle(16, 16, 48, 48), new HashMap<>(), layer);
            boolean cacti = kinds.size() > 1;
            assertEquals(cacti, result.placed().values().stream().anyMatch(block -> block.name.equals("minecraft:cactus")));
            int inside = trunks(result.placed()).size();
            fixUp(result);
            assertTrue(trunks(result.placed()).size() > inside);
            trunks.add(trunks(result.placed()));
        }
        assertFalse(trunks.getFirst().isEmpty());
        assertTrue(trunks.get(1).containsAll(trunks.get(0)));
    }

    @Test
    void aCactusStaysOutOfWhateverItsArmsWouldTouch() throws Exception {
        Result open = export(new Rectangle(16, 16, 48, 48), new HashMap<>());
        open.placed().clear();
        List<Woodland.Block> blocks = new ArrayList<>();
        for (int y = 0; y < 12; y++) {
            blocks.add(new Woodland.Block(0, y, 0, "minecraft:cactus"));
        }
        blocks.add(new Woodland.Block(1, 9, 0, "minecraft:cactus"));
        Woodland.Tree cactus = new Woodland.Tree(40, 63, 40, blocks, null);
        assertTrue(Room.fitsCactus(open.world(), open.dimension(), cactus));
        for (List<Integer> solid : List.of(List.of(41, 40, 72), List.of(42, 40, 72), List.of(40, 39, 74))) {
            open.placed().clear();
            open.placed().put(solid, Material.STONE);
            assertTrue(Room.fits(open.world(), open.dimension(), cactus), "a tree would still go here");
            assertFalse(Room.fitsCactus(open.world(), open.dimension(), cactus), solid.toString());
            // WorldPainter lets anything replace a cactus.
            open.placed().put(solid, Material.get("minecraft:cactus"));
            assertFalse(Room.fitsCactus(open.world(), open.dimension(), cactus), solid.toString());
        }
    }

    @Test
    void uprootedTreesHoldTheGroundTheyStoodOnAndLieAcrossTheBorder() throws Exception {
        soil = Material.get("minecraft:brown_mushroom_block");
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setDeadTrees(new ArborTree.DeadTrees(100, 0.4, 0, 0, 0, 1, 0, 0, 40, 0.3, 0.6, 0, 0));
        String oak = Files.readString(Path.of("presets/trees/english_oak.json"));
        for (int level : new int[]{0, 66}) {
            waterLevel = level;
            Result result = exportDesign(new Rectangle(16, 16, 96, 96), new HashMap<>(), layer, oak, true);
            Map<List<Integer>, Material> placed = result.placed();
            assertTrue(placed.keySet().stream().allMatch(at -> at.get(0) >= 16 && at.get(0) < 112), "outside the area");
            assertTrue(result.fixups().size() > 1);
            int inside = placed.size();
            fixUp(result);
            assertTrue(placed.size() > inside, "nothing on the border");
            long wood = placed.values().stream().filter(block -> block.name.matches(".*_(wood|log)")).count();
            assertTrue(wood > 200, "wood " + wood);
            assertTrue(placed.entrySet().stream().anyMatch(block -> block.getKey().get(2) > 62
                    && block.getValue() == soil), "no ground in the roots");
            assertTrue(placed.values().stream().noneMatch(block -> block.name.startsWith("arbor:")
                    || block.name.endsWith("leaves")));
            if (level > 0) {
                assertEquals(Set.of(), placed.entrySet().stream()
                        .filter(block -> block.getKey().get(2) > 62 && block.getKey().get(2) <= level
                                && !block.getValue().containsWater() && !block.getValue().opaque
                                && !block.getValue().isNamed("minecraft:ice"))
                        .map(block -> block.getValue().toString()).collect(Collectors.toSet()), "dry under water");
            }
        }
        waterLevel = 0;
        soil = Material.SAND;
        assertTrue(exportDesign(new Rectangle(16, 16, 96, 96), new HashMap<>(), layer, oak, true).placed()
                .values().stream().noneMatch(block -> block == Material.SAND), "sand would fall out");
    }

    @Test
    void aLogStaysOutOfRockAndPushesLeavesAside() throws Exception {
        Result open = export(new Rectangle(16, 16, 48, 48), new HashMap<>());
        List<Woodland.Block> blocks = new ArrayList<>();
        for (int x = 0; x < 10; x++) {
            blocks.add(new Woodland.Block(x, 0, 0, "minecraft:oak_log[axis=x]"));
        }
        Woodland.Tree log = new Woodland.Tree(40, 63, 40, blocks, null, true);
        open.placed().clear();
        for (int x = 40; x < 50; x++) {
            open.placed().put(List.of(x, 40, 63), Material.get(x < 45 ? "minecraft:oak_leaves" : "minecraft:oak_fence"));
        }
        assertTrue(Room.fitsFallen(open.world(), open.dimension(), log));
        Room.clearForFallen(open.world(), open.dimension(), log);
        assertTrue(open.placed().values().stream().allMatch(block -> block == Material.AIR), open.placed().toString());
        for (String solid : List.of("oak_log")) {
            open.placed().put(List.of(44, 40, 63), Material.get("minecraft:" + solid));
            open.placed().put(List.of(45, 40, 63), Material.get("minecraft:" + solid));
            assertFalse(Room.fitsFallen(open.world(), open.dimension(), log), solid);
            Room.clearForFallen(open.world(), open.dimension(), log);
            assertTrue(open.world().getMaterialAt(44, 40, 63).isNamed("minecraft:" + solid));
        }
    }

    @Test
    void aLogDoesNotGoThroughAThinWallHoweverLongItIs() throws Exception {
        Result open = export(new Rectangle(16, 16, 48, 48), new HashMap<>());
        List<Woodland.Block> blocks = new ArrayList<>();
        for (int x = 0; x < 60; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < 3; y++) {
                    blocks.add(new Woodland.Block(x, y, z, "minecraft:oak_log[axis=x]"));
                }
            }
        }
        Woodland.Tree log = new Woodland.Tree(40, 63, 40, blocks, null, true);
        open.placed().clear();
        assertTrue(Room.fitsFallen(open.world(), open.dimension(), log));
        for (int z = 40; z < 43; z++) {
            for (int y = 63; y < 66; y++) {
                open.placed().put(List.of(60, z, y), Material.STONE);
            }
        }
        assertFalse(Room.fitsFallen(open.world(), open.dimension(), log));
    }

    @Test
    void everyKindOfDeadTreeExportsInEveryMode() throws Exception {
        String oak = Files.readString(Path.of("presets/trees/english_oak.json"));
        ArborTree.DeadTrees none = ArborTree.DeadTrees.NONE;
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setDeadTrees(new ArborTree.DeadTrees(100, none.branchesOnGround(), none.growth(), none.standing(),
                none.snapped(), none.uprooted(), none.stump(), none.leaning(), none.highestBreak(), none.trunkBreakage(),
                none.branchBreakage(), 100, none.deadBushes()));
        for (String mode : List.of("biomes", "keep", "survival")) {
            layer.setKeepBiomes(mode.equals("keep"));
            layer.setSurvival(mode.equals("survival"));
            Result result = exportDesign(new Rectangle(16, 16, 96, 96), new HashMap<>(), layer, oak, true);
            fixUp(result);
            Set<String> names = result.placed().values().stream().map(material -> material.name).collect(Collectors.toSet());
            assertTrue(names.stream().noneMatch(name -> name.startsWith("arbor:")), names.toString());
            assertEquals(mode.equals("biomes"), names.contains("minecraft:oak_leaves"), mode + names);
            if (mode.equals("survival")) {
                assertTrue(names.stream().allMatch(name -> name.endsWith("_wood") || name.endsWith("_log")
                        || Set.of("minecraft:air", "minecraft:snow").contains(name)), names.toString());
            }
        }
    }

    @Test
    void conquestTreesStandAliveInWaterAndAcrossTheBorder() throws Exception {
        waterLevel = 70;
        rise = 0.1;
        String oak = Files.readString(Path.of("presets/trees/english_oak.json"));
        String unpicked = oak.replaceFirst("\"shapes\":\\s*\\{", "\"shapes\": {\"mode\": \"conquest\",");
        String message = assertThrows(IllegalStateException.class, () -> exportDesign(new Rectangle(16, 16, 48, 48),
                new HashMap<>(), new ArborTree("Trees", Color.GREEN), unpicked, true)).getMessage();
        assertTrue(message.contains("Pick the Conquest Reforged wood and leaves first"), message);
        String design = unpicked.replaceFirst("\"shapes\"", "\"conquest\": {\"wood\": \"beech\", \"leaves\": \"larch\"}, \"shapes\"");
        List<Map<List<Integer>, Material>> exports = new ArrayList<>();
        for (boolean harsh : new boolean[]{false, true}) {
            ArborTree layer = new ArborTree("Trees", Color.GREEN);
            layer.setSnow(1);
            if (harsh) {
                ArborTree.DeadTrees none = ArborTree.DeadTrees.NONE;
                layer.setDeadTrees(new ArborTree.DeadTrees(100, none.branchesOnGround(), none.growth(), none.standing(),
                        none.snapped(), none.uprooted(), none.stump(), none.leaning(), none.highestBreak(),
                        none.trunkBreakage(), none.branchBreakage(), none.leafy(), none.deadBushes()));
                layer.setMoss(new ArborTree.Growth(ArborTree.GrowthMode.EVERYWHERE, 1));
                layer.setSurvival(true);
            }
            // Its id seeds the trees.
            Result result = exportDesign(new Rectangle(16, 16, 48, 48), new HashMap<>(), layer, design, true);
            assertFalse(result.fixups().isEmpty());
            fixUp(result);
            exports.add(result.placed());
        }
        for (Map<List<Integer>, Material> placed : exports) {
            Set<String> others = placed.values().stream().map(material -> material.name)
                    .filter(name -> !name.startsWith("conquest:")).collect(Collectors.toSet());
            assertTrue(Set.of("minecraft:snow", "minecraft:snow_block", "minecraft:air", "minecraft:water", "minecraft:ice")
                    .containsAll(others), others.toString());
            assertTrue(placed.values().stream().anyMatch(material -> material.name.equals("conquest:larch_needles")));
            assertTrue(placed.values().stream().anyMatch(material -> material.name.contains("_diagonal_") || material.name.contains(":diagonal_")));
            int[] logged = {0};
            placed.forEach((at, material) -> {
                boolean under = at.get(2) > ground(at.get(0)) && at.get(2) <= waterLevel;
                if (under && material.name.startsWith("conquest:") && !material.name.endsWith("_log_bark")) {
                    assertEquals("true", material.getProperty("waterlogged"), material + " at " + at);
                    logged[0]++;
                } else if (at.get(2) > waterLevel) {
                    assertFalse(material.containsWater(), material + " at " + at);
                }
            });
            assertTrue(logged[0] > 20, "waterlogged blocks: " + logged[0]);
        }
    }

    private static void fixUp(Result result) {
        result.fixups().forEach(fixup -> fixup.fixup(result.world(), result.dimension(), JAVA_ANVIL_1_18, null, null));
    }

    private static Set<List<Integer>> trunks(Map<List<Integer>, Material> placed) {
        return placed.entrySet().stream().filter(block -> block.getKey().get(2) == 63
                && block.getValue().name.endsWith("_wood")).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    @Test
    void bushesReplaceGrassAndGroundCoverButNotLeaves() throws Exception {
        Map<List<Integer>, Material> world = new HashMap<>();
        Material leaves = Material.get("minecraft:acacia_leaves");
        for (int x = 16; x < 64; x++) {
            for (int z = 16; z < 64; z++) {
                if (x < 32) {
                    world.put(List.of(x, z, 63), Material.get("minecraft:sunflower", "half", "lower"));
                    world.put(List.of(x, z, 64), Material.get("minecraft:sunflower", "half", "upper"));
                } else {
                    world.put(List.of(x, z, 63), x < 48 ? Material.get("minecraft:moss_carpet") : leaves);
                }
            }
        }
        Map<List<Integer>, Material> before = new HashMap<>(world);
        Map<List<Integer>, Material> after = export(new Rectangle(16, 16, 48, 48), world, "bushes/leafy_bush.json", false)
                .placed();

        int[] replaced = new int[3];
        before.forEach((at, material) -> {
            if (after.get(at) != material) {
                replaced[at.get(0) / 16 - 1]++;
            }
        });
        assertTrue(replaced[0] > 50, "over tall plants");
        assertTrue(replaced[1] > 50, "over ground cover");
        assertEquals(0, replaced[2], "leaves stay");
        after.forEach((at, material) -> {
            if (material.isPropertySet("half")) {
                int other = at.get(2) + (material.getProperty("half").equals("lower") ? 1 : -1);
                assertTrue(after.getOrDefault(List.of(at.get(0), at.get(1), other), Material.AIR)
                        .isNamedSameAs(material), "half a " + material + " at " + at);
            }
        });
    }

    @Test
    void treesAndBushesStandInWaterWaterloggedAndCactiDoNot() throws Exception {
        waterLevel = 65;
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setBushDensity(200);
        List<ArborTree.Design> designs = new ArrayList<>();
        for (String design : new String[]{"trees/english_oak.json", "bushes/leafy_bush.json", "cacti/organ_pipe.json"}) {
            designs.add(new ArborTree.Design(design, Files.readString(Path.of("presets", design))
                    .replace("\"fences\": 0.15", "\"fences\": 1"), 100, 300));
        }
        layer.setDesigns(designs);
        layer.setRootFlare(true);
        Rectangle area = new Rectangle(16, 16, 48, 48);
        Result result = exportLayer(area, new HashMap<>(), layer);
        // Trees over the border come after the water has frozen.
        new FrostExporter(result.dimension(), JAVA_ANVIL_1_18, null).addFeatures(area, area, result.world());
        int inside = trunks(result.placed()).size();
        fixUp(result);
        assertTrue(inside > 0);
        assertTrue(trunks(result.placed()).size() > inside, "no trees on the border");

        int logged = 0;
        for (Map.Entry<List<Integer>, Material> block : result.placed().entrySet()) {
            Material material = block.getValue();
            boolean under = block.getKey().get(2) > 62 && block.getKey().get(2) <= waterLevel;
            assertFalse(material.isNamed("minecraft:cactus"));
            if (under) {
                assertTrue(material.containsWater() || material.opaque || material.isNamed("minecraft:ice"),
                        material + " at " + block.getKey());
                logged += material.is(Material.WATERLOGGED) ? 1 : 0;
            } else if (block.getKey().get(2) > waterLevel) {
                assertFalse(material.containsWater(), material + " at " + block.getKey());
            }
        }
        assertTrue(logged > 50, "waterlogged blocks: " + logged);

        // On the bed, three deep: a root in the top of the ground, a gate, a buried vine, a tall plant and one clear of the water.
        result.placed().clear();
        Woodland.Tree tree = new Woodland.Tree(40, 63, 40, List.of(
                new Woodland.Block(0, 0, 0, "minecraft:oak_log[axis=y]"),
                new Woodland.Block(1, -1, 0, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight]", false, true),
                new Woodland.Block(1, 1, 0, "minecraft:oak_fence_gate[facing=north,in_wall=false,open=true,powered=false]"),
                new Woodland.Block(2, 1, 0, "minecraft:vine[north=true]"),
                new Woodland.Block(3, 2, 0, "minecraft:large_fern[half=lower]"),
                new Woodland.Block(3, 3, 0, "minecraft:large_fern[half=upper]"),
                new Woodland.Block(2, 3, 0, "minecraft:vine[north=true]")), null);
        assertEquals(Set.of("minecraft:oak_log[axis=y]",
                "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=true]",
                "minecraft:oak_fence[north=false,east=true,south=false,west=true]", "minecraft:vine[north=true]"),
                Room.inWater(result.world(), result.dimension(), tree, false).blocks().stream()
                        .map(Woodland.Block::state).collect(Collectors.toSet()));
        assertEquals(4, Room.inWater(result.world(), result.dimension(), tree, false).blocks().size());
    }

    @Test
    void survivalTreesLeaveNoHalfPlantsAndNoneOnTheirRoots() throws Exception {
        Map<List<Integer>, Material> world = new HashMap<>();
        for (int x = 16; x < 64; x++) {
            for (int z = 16; z < 64; z++) {
                world.put(List.of(x, z, 63), Material.get("minecraft:sunflower", "half", "lower"));
                world.put(List.of(x, z, 64), Material.get("minecraft:sunflower", "half", "upper"));
            }
        }
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setSurvival(true);
        Map<List<Integer>, Material> after = exportDesign(new Rectangle(16, 16, 48, 48), world, layer,
                Files.readString(Path.of("presets/trees", "english_oak.json")), true).placed();

        assertTrue(after.entrySet().stream().anyMatch(block -> block.getKey().get(2) == 62
                && block.getValue().name.endsWith("_wood")), "no roots");
        after.forEach((at, material) -> {
            if (material.isNamed("minecraft:sunflower")) {
                boolean lower = material.getProperty("half").equals("lower");
                assertTrue(after.getOrDefault(List.of(at.get(0), at.get(1), at.get(2) + (lower ? 1 : -1)), Material.AIR)
                        .isNamedSameAs(material), "half a sunflower at " + at);
                assertTrue(!lower || !after.containsKey(List.of(at.get(0), at.get(1), 62)), "on a root at " + at);
            }
        });
    }

    @Test
    void theLayerCanPutMossFungusAndLichenOnEveryTreeOrNone() throws Exception {
        Rectangle area = new Rectangle(32, 32, 48, 48);
        String bare = Files.readString(Path.of("presets/trees", "apple.json"));
        String mossy = bare.replaceFirst("\\{", "{\"decorators\":{\"moss\":{\"enabled\":true}},");
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        assertEquals(Set.of(), growths(exportDesign(area, new HashMap<>(), layer, bare, false)));
        assertEquals(Set.of("minecraft:moss_block"), growths(exportDesign(area, new HashMap<>(), layer, mossy, false)));
        layer.setMoss(new ArborTree.Growth(ArborTree.GrowthMode.NONE, 0.5));
        assertEquals(Set.of(), growths(exportDesign(area, new HashMap<>(), layer, mossy, false)));
        ArborTree.Growth everywhere = new ArborTree.Growth(ArborTree.GrowthMode.EVERYWHERE, 0.3);
        layer.setMoss(everywhere);
        layer.setFungus(everywhere);
        layer.setLichen(everywhere);
        assertEquals(Set.of("minecraft:moss_block", "minecraft:shelf_mushroom", "minecraft:dead_tube_coral_fan"), growths(exportDesign(area, new HashMap<>(), layer, bare, false)));
        layer.setFungusTrees(0);
        assertFalse(growths(exportDesign(area, new HashMap<>(), layer, bare, false)).contains("minecraft:shelf_mushroom"));
        layer.setLichenTrees(0);
        assertEquals(Set.of("minecraft:moss_block"), growths(exportDesign(area, new HashMap<>(), layer, bare, false)));
        layer.setSurvival(true);
        assertEquals(Set.of(), growths(exportDesign(area, new HashMap<>(), layer, mossy, false)));
    }

    private static Set<String> growths(Result result) {
        // Whether any fan stands or hangs is up to the layer's random ID.
        return result.placed().values().stream().map(material -> material.name.replace("_wall_fan", "_fan"))
                .filter(name -> name.matches(".*(moss_block|shelf_mushroom|coral).*")).collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void snowLiesOnlyOnFrostAndLeavesTheGroundUnderItToFrost() throws Exception {
        Rectangle area = new Rectangle(16, 16, 96, 96);
        String design = Files.readString(Path.of("presets/trees", "western_hemlock.json"));
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setForest(new ArborTree.Forest(0.5, 0, 0.1, 0, 0, 1, 90, 60, 15, 40));
        Result bare = exportDesign(area, new HashMap<>(), layer, design, false);
        layer.setSnow(1);
        Result snowy = exportDesign(area, new HashMap<>(), layer, design, false);

        Map<List<Integer>, Material> changed = new HashMap<>(snowy.placed());
        changed.entrySet().removeAll(bare.placed().entrySet());
        assertTrue(changed.size() > 100, "snow blocks " + changed.size());
        assertTrue(changed.keySet().stream().allMatch(at -> at.get(0) < 64), "snow without frost");
        assertTrue(changed.containsValue(Material.get("minecraft:snow_block")), "no snowy logs");

        for (Result result : List.of(bare, snowy)) {
            new FrostExporter(result.dimension(), JAVA_ANVIL_1_18, null).addFeatures(area, area, result.world());
        }
        for (int x = 16; x < 64; x++) {
            for (int z = 16; z < 112; z++) {
                List<Integer> ground = List.of(x, z, 63);
                assertEquals(bare.placed().getOrDefault(ground, Material.AIR).isNamed("minecraft:snow"),
                        snowy.placed().getOrDefault(ground, Material.AIR).isNamed("minecraft:snow"),
                        "snow on the ground at " + ground);
            }
        }
    }

    @Test
    void aTreeKeepsItsOwnTallPlants() throws Exception {
        Map<List<Integer>, Material> placed = export(new Rectangle(16, 16, 96, 96), new HashMap<>(), "trees/willow.json", true)
                .placed();
        assertTrue(placed.entrySet().stream().anyMatch(block -> block.getValue().isNamed("minecraft:tall_grass")
                && placed.getOrDefault(List.of(block.getKey().get(0), block.getKey().get(1), block.getKey().get(2) + 1),
                Material.AIR).isNamed("minecraft:tall_grass")), "no strand of tall grass");
    }

    @Test
    void treesLeaveStairsInTheirCrownsAlone() throws Exception {
        Map<List<Integer>, Material> stairs = new HashMap<>();
        for (int x = 16; x < 64; x++) {
            for (int z = 16; z < 64; z++) {
                for (int y = 70; y <= 71; y++) {
                    stairs.put(List.of(x, z, y), Material.get("minecraft:oak_stairs", "half", "bottom"));
                }
            }
        }
        Map<List<Integer>, Material> after = export(new Rectangle(16, 16, 48, 48), new HashMap<>(stairs)).placed();
        assertTrue(after.size() > stairs.size(), "no trees");
        assertTrue(after.entrySet().containsAll(stairs.entrySet()), "stairs removed");
    }

    @Test
    void theLayerPreviewShowsDesignsWithABiome() throws Exception {
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        String design = Files.readString(Path.of("presets/trees", "apple.json"))
                .replaceFirst("\"tree\": *\\{", "\"tree\": {\"biome\": \"minecraft:taiga\",");
        layer.setDesigns(List.of(new ArborTree.Design("design.json", design, 100, 100)));
        assertEquals("minecraft:taiga", ArborTree.preset(Path.of("design.json"), design).tree().biome());

        LayerPreviewCreator preview = new LayerPreviewCreator();
        preview.setLayer(layer);
        MinecraftWorldObject world = preview.renderPreview();

        assertTrue(java.util.stream.IntStream.range(0, 128 * 128).anyMatch(at -> java.util.stream.IntStream
                .range(0, world.getMaxHeight()).anyMatch(y -> world.getMaterialAt(at % 128, at / 128, y).name
                        .endsWith("_leaves"))), "no trees in the preview");
    }

    @Test
    void treesStandOnSlopes() throws Exception {
        Rectangle area = new Rectangle(16, 16, 96, 96);
        int[] trunks = new int[2];
        for (int i = 0; i < 2; i++) {
            rise = 0.5 * i;
            ArborTree layer = new ArborTree("Trees", Color.GREEN);
            String design = Files.readString(Path.of("presets/trees", "apple.json"));
            trunks[i] = (int) exportDesign(area, new HashMap<>(), layer, design, false).placed().entrySet().stream()
                    .filter(block -> block.getKey().get(2) == ground(block.getKey().get(0)) + 2
                            && block.getValue().name.endsWith("_wood")).count();
        }
        assertTrue(trunks[1] > trunks[0] / 2, trunks[1] + " on a slope, " + trunks[0] + " on flat ground");
    }

    /**
     * Every part of a cactus hangs together, by faces or by the edges of its diagonal steps, and stands on the ground.
     */
    @Test
    void everyStemOfAClusterStandsOnRoughAndSteepGroundAndNotOverAPit() throws Exception {
        List<Path> designs = List.of(Path.of("presets/cacti/organ_pipe.json"),
                Path.of("presets/cacti/prickly_pear.json"), Path.of("presets/cacti/cardon.json"));
        int crossing = 0;
        bumps = 3;
        for (int x = 0; x < 128; x += 9) {
            for (int y = 0; y < 128; y++) {
                pit.add(List.of(x, y));
            }
        }
        for (double steep : new double[]{0, 0.6, 1.5}) {
            rise = steep;
            for (Path design : designs) {
                ArborTree layer = new ArborTree("Cacti", Color.GREEN);
                layer.setCactusDensity(60);
                Result result = exportDesign(new Rectangle(16, 16, 96, 96), new HashMap<>(), layer,
                        Files.readString(design), false);
                // With WorldPainter's removal of plants from invalid blocks off, or it takes most of a cactus itself.
                JavaExportSettings settings = new JavaExportSettings(LEAVE_FLOATING, LEAVE_FLOATING, LEAVE_FLOATING, LEAVE_FLOATING,
                        LEAVE_FLOATING, false, false, false, false, false, false, false, false);
                crossing += result.fixups().size();
                result.fixups().forEach(fixup -> fixup.fixup(result.world(), result.dimension(), JAVA_ANVIL_1_18, null, settings));
                Map<List<Integer>, Material> placed = result.placed();
                Set<List<Integer>> left = placed.entrySet().stream().filter(block -> block.getValue().name.matches(".*(cactus|melon|_wall)"))
                        .map(Map.Entry::getKey).collect(Collectors.toSet());
                assertFalse(left.isEmpty(), design.toString());
                while (!left.isEmpty()) {
                    Deque<List<Integer>> next = new ArrayDeque<>(List.of(left.iterator().next()));
                    left.remove(next.getFirst());
                    boolean stands = false;
                    while (!next.isEmpty()) {
                        List<Integer> at = next.remove();
                        int x = at.get(0);
                        int y = at.get(1);
                        int z = at.get(2);
                        // On top of the ground, or coming out of a hillside that hides the block before it.
                        for (int[] side : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            stands |= z <= ground(x + side[0], y + side[1]) + (side[0] == 0 && side[1] == 0 ? 1 : 0)
                                    && !pit.contains(List.of(x + side[0], y + side[1]));
                        }
                        for (int dz = -1; dz <= 1; dz++) {
                            for (int[] side : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                                List<Integer> beside = List.of(x + side[0], y + side[1], z + dz);
                                if (left.remove(beside)) {
                                    next.add(beside);
                                }
                            }
                        }
                    }
                    assertTrue(stands, design + " floats at rise " + steep);
                }
            }
        }
        assertTrue(crossing > 0, "none cross the border");
    }

    private int ground(int x, int y) {
        return ground(x) + (int) Math.round(bumps * Math.sin(x * 0.7) * Math.cos(y * 0.9));
    }

    private int ground(int x) {
        return 62 + (int) Math.floor(x * rise);
    }

    private Result export(Rectangle exported, Map<List<Integer>, Material> placed) throws Exception {
        // Roots off: they go into the ground and have their own tests.
        return export(exported, placed, "trees/apple.json", false);
    }

    private Result export(Rectangle exported, Map<List<Integer>, Material> placed, String design, boolean rootFlare)
            throws Exception {
        return exportDesign(exported, placed, new ArborTree("Trees", Color.GREEN),
                Files.readString(Path.of("presets", design)), rootFlare);
    }

    private Result exportDesign(Rectangle exported, Map<List<Integer>, Material> placed, ArborTree layer, String design,
                                boolean rootFlare) throws Exception {
        layer.setRootFlare(rootFlare);
        layer.setDesigns(List.of(new ArborTree.Design("design.json", design, 100, 100)));
        return exportLayer(exported, placed, layer);
    }

    private Result exportLayer(Rectangle exported, Map<List<Integer>, Material> placed, ArborTree layer) {
        TileFactory tiles = TileFactoryFactory.createFlatTileFactory(1, Terrain.GRASS, -64, 320, 62, 0, false, false);
        Dimension dimension = new World2(JAVA_ANVIL_1_18, 1, tiles).getDimension(Dimension.Anchor.NORMAL_DETAIL);
        if (dimension == null) {
            dimension = new Dimension(new World2(JAVA_ANVIL_1_18, -64, 320), "Surface", 1, tiles,
                    Dimension.Anchor.NORMAL_DETAIL);
        }
        Tile tile = tiles.createTile(0, 0);
        for (int x = 0; x < 128; x++) {
            for (int y = 0; y < 128; y++) {
                tile.setHeight(x, y, ground(x, y));
                tile.setWaterLevel(x, y, waterLevel);
            }
        }
        dimension.addTile(tile);
        for (int x = 0; x < 128; x++) {
            for (int y = 0; y < 128; y++) {
                dimension.setLayerValueAt(layer, x, y, 15);
                dimension.setBitLayerValueAt(Frost.INSTANCE, x, y, x < 64);
            }
        }

        MinecraftWorld world = (MinecraftWorld) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{MinecraftWorld.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMinHeight" -> -64;
                    case "isChunkPresent" -> false;
                    case "getMaxHeight" -> 320;
                    case "getHighestNonAirBlock" -> 160;
                    case "getMaterialAt" -> placed.getOrDefault(List.of((int) args[0], (int) args[1], (int) args[2]),
                            (int) args[2] <= ground((int) args[0], (int) args[1]) && !pit.contains(List.of((int) args[0], (int) args[1])) ? soil
                                    : (int) args[2] <= waterLevel ? Material.WATER : Material.AIR);
                    case "setMaterialAt" -> {
                        placed.put(List.of((int) args[0], (int) args[1], (int) args[2]), (Material) args[3]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        List<Fixup> fixups = ((ArborTreeExporter) layer.getExporter(dimension, JAVA_ANVIL_1_18, null))
                .addFeatures(exported, exported, world);
        return new Result(placed, fixups, dimension, world);
    }

    private record Result(Map<List<Integer>, Material> placed, List<Fixup> fixups, Dimension dimension,
                          MinecraftWorld world) {
    }
}
