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

package com.jeffch.arbor.shape;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Leaves of Conquest Reforged. They all share one bushy shape that reaches half a block past its own block, and some
 * trees have more shapes for the rim of the crown and its top.
 *
 * @param name    Name in a design, such as beech; empty while the design has not picked any.
 * @param block   Block name.
 * @param upright Picture of the upright planes.
 * @param tilted  Picture of the tilted planes.
 * @param tinted  Whether the biome colors them.
 * @param rim     Shape for the rim of the crown.
 * @param rimBlock Block state of the rim's shape, with %1$d for how far it turns and %2$s for its side.
 * @param top     Block state of the top; empty when these leaves have none.
 */
public record ConquestLeaves(String name, String block, String upright, String tilted, boolean tinted, Rim rim,
                             String rimBlock, String top) {
    /**
     * What grows at the rim of the crown.
     */
    public enum Rim {
        /** The same leaves as everywhere else. */
        LEAVES,
        /** A drooping bough of needles that points out of the crown. */
        BOUGH,
        /** Upright tufts of long needles. */
        TUFTS,
        /** Thin hanging twigs, beside the leaves and not in place of them. */
        TWIGS
    }

    /**
     * Which part of the crown a block of leaves is for.
     */
    public enum Part {
        INSIDE, RIM, TOP
    }

    /**
     * Stands in until the design picks leaves: their shape shows, but they have no block.
     */
    public static final ConquestLeaves UNSET = new ConquestLeaves("", "", "unset_leaves", "unset_leaves", false, Rim.LEAVES, "", "");
    /** Picked for a tree with no leaves. */
    public static final String NONE = "none";
    public static final int HEADINGS = 12;
    static final int BOUGHS = 4;
    private static final String[] SIDES = {"north", "east", "south", "west"};
    private static final Map<String, ConquestLeaves> ALL = all();

    private static Map<String, ConquestLeaves> all() {
        Map<String, ConquestLeaves> leaves = new LinkedHashMap<>();
        // The mod draws vanilla's leaf blocks its own way, two of them as another tree's.
        vanilla(leaves, "acacia", "acacia", 1, 1, true);
        own(leaves, "ash", "ash_tree_leaves", "_1", "_1", true);
        own(leaves, "aspen", "aspen_leaves", "_1", "_1", false);
        own(leaves, "autumnal_aspen", "autumnal_aspen_leaves", "_1", "_1", false);
        own(leaves, "autumnal_beech", "autumnal_beech_tree_leaves", "_1", "_1", false);
        own(leaves, "autumnal_birch", "autumnal_birch_leaves", "", "", false);
        own(leaves, "autumnal_horse_chestnut", "autumnal_horse_chestnut_leaves", "", "", false);
        own(leaves, "autumnal_maple", "autumnal_maple_leaves", "", "", false);
        own(leaves, "autumnal_oak", "autumnal_oak_leaves", "", "", false);
        vanilla(leaves, "azalea", "azalea", 1, 2, false);
        own(leaves, "beech", "beech_tree_leaves", "_1", "_1", true);
        vanilla(leaves, "birch", "birch", 1, 2, true);
        own(leaves, "bright_autumnal_beech", "bright_autumnal_beech_tree_leaves", "_1", "_1", false);
        vanilla(leaves, "cherry", "cherry", 1, 1, false);
        leaves.put("cypress", new ConquestLeaves("cypress", "conquest:cypress_leaves", "cypress/cypress_leaves", "cypress/cypress_leaves",
                false, Rim.LEAVES, "", "conquest:cypress_leaves_top[toggle=1]"));
        own(leaves, "dark_beech", "dark_beech_tree_leaves", "_1", "_2", true);
        own(leaves, "dark_deciduous", "dark_deciduous_leaves", "_1", "_2", false);
        own(leaves, "dark_spruce", "dark_spruce_needles", "_1", "_1", false);
        vanilla(leaves, "eucalyptus", "jungle", 1, 2, true);
        own(leaves, "faded_autumnal_beech", "faded_autumnal_beech_tree_leaves", "_1", "_1", false);
        vanilla(leaves, "flowering_azalea", "flowering_azalea", 1, 1, false);
        own(leaves, "horse_chestnut", "horse_chestnut_leaves", "_1", "_1", false);
        own(leaves, "larch", "larch_needles", "_1", "_1", false);
        own(leaves, "light_spruce", "light_spruce_needles", "_1", "_1", false);
        leaves.put("mangrove", new ConquestLeaves("mangrove", "minecraft:mangrove_leaves", "mangrove_leaves", "mangrove_leaves",
                true, Rim.LEAVES, "", ""));
        vanilla(leaves, "maple", "dark_oak", 1, 2, true);
        vanilla(leaves, "oak", "oak", 1, 2, true);
        own(leaves, "orange_autumnal_larch", "orange_autumnal_larch_needles", "_1", "_1", false);
        own(leaves, "pine", "pine_needles", "_1", "_2", false);
        vanilla(leaves, "spruce", "spruce", 2, 2, true);
        own(leaves, "yellow_autumnal_larch", "yellow_autumnal_larch_needles", "_1", "_1", false);
        boughs(leaves, "dark_spruce", "spruce");
        boughs(leaves, "light_spruce", "light_spruce");
        boughs(leaves, "larch", "larch");
        boughs(leaves, "yellow_autumnal_larch", "yellow_larch");
        boughs(leaves, "orange_autumnal_larch", "orange_larch");
        rim(leaves, "pine", Rim.TUFTS, "conquest:pine_needles_clump[toggle=1]", "conquest:pine_needles_top[layers=8,toggle=1]");
        rim(leaves, "birch", Rim.TWIGS, "conquest:birch_downward_branches[facing=%2$s,position=2,toggle=2,type=bottom]", "");
        rim(leaves, "ash", Rim.TWIGS, "conquest:ash_downward_branches[facing=%2$s,position=2,toggle=2,type=bottom]", "");
        return leaves;
    }

    private static void boughs(Map<String, ConquestLeaves> into, String name, String tree) {
        rim(into, name, Rim.BOUGH, "conquest:" + tree + "_leaf_long_branch[facing=%2$s,toggle=%1$d,type=",
                "conquest:" + tree + "_leaf_top");
    }

    private static void rim(Map<String, ConquestLeaves> into, String name, Rim rim, String rimBlock, String top) {
        into.computeIfPresent(name, (key, l) -> new ConquestLeaves(name, l.block, l.upright, l.tilted, l.tinted, rim, rimBlock, top));
    }

    /**
     * Block state of one block of these leaves.
     *
     * @param part    Part of the crown it is for.
     * @param heading Way it points; see {@link #heading}. A bough adds {@link #HEADINGS} times its kind: 0 for a flat
     *                one, 1 for the same half a block higher, 2 and 3 for two tall sprays of twigs.
     */
    String state(Part part, int heading) {
        return switch (part) {
            case INSIDE -> block + "[distance=" + BlockResolver.UNTRACKED_LEAF_DISTANCE + ",persistent=true,waterlogged=false]";
            case RIM -> {
                // The mod's tall sprays reach furthest away from the side they face.
                String side = SIDES[heading % HEADINGS / 3];
                int bough = heading / HEADINGS;
                yield rim != Rim.BOUGH ? String.format(Locale.ROOT, rimBlock, heading % 3 + 1, side)
                        : bough >= 2 ? rimBlock.substring(0, rimBlock.indexOf("_long_branch")) + "_branch[facing=" + SIDES[(heading % HEADINGS / 3 + 2) % 4]
                        + ",toggle=" + (bough - 1) + "]"
                        : String.format(Locale.ROOT, rimBlock, heading % 3 + 1, side) + (bough == 0 ? "bottom]" : "top]");
            }
            case TOP -> top;
        };
    }

    /**
     * The closest way for a bough to point: three for each side, starting north and going clockwise. The first goes
     * straight out, the second leans 20 degrees clockwise and the third 20 degrees the other way.
     *
     * @param x East part of the direction.
     * @param z South part.
     */
    static int heading(double x, double z) {
        double angle = Math.toDegrees(Math.atan2(x, -z));
        long side = Math.round(angle / 90);
        double lean = angle - side * 90;
        return Math.floorMod((int) side, 4) * 3 + (lean > 10 ? 1 : lean < -10 ? 2 : 0);
    }

    /**
     * Pictures the rim and top need, besides {@link #upright} and {@link #tilted}: the rim's, then the lower and
     * upper part of the top.
     */
    public List<String> extraPictures() {
        String needles = block.replace("conquest:", "").replace("_autumnal", "");
        return switch (rim) {
            case BOUGH -> List.of(needles + "_branch", needles + "_2", needles + "_tip");
            case TUFTS -> List.of("pine/bush", "pine/bush", "pine/top");
            case TWIGS -> List.of(name + "_branches", name + "_branches_leaves");
            case LEAVES -> top.isEmpty() ? List.of() : List.of(upright, "cypress/cypress_leaves_top_1", "cypress/cypress_leaves_top_1");
        };
    }

    private static void own(Map<String, ConquestLeaves> into, String name, String block, String upright, String tilted,
                            boolean tinted) {
        into.put(name, new ConquestLeaves(name, "conquest:" + block, block + upright, block + tilted, tinted, Rim.LEAVES, "", ""));
    }

    private static void vanilla(Map<String, ConquestLeaves> into, String name, String tree, int upright, int tilted,
                                boolean tinted) {
        String picture = name + "_leaves_";
        into.put(name, new ConquestLeaves(name, "minecraft:" + tree + "_leaves", picture + upright, picture + tilted, tinted,
                Rim.LEAVES, "", ""));
    }

    /**
     * Start of the texture ids of these leaves, which the name of a picture ends.
     */
    public String textures() {
        return block.startsWith("minecraft:") ? "minecraft:block/" : "conquest:block/9_organic/2_leaves/";
    }

    /**
     * Every kind of leaves by name, in alphabetical order.
     */
    public static List<String> names() {
        return List.copyOf(ALL.keySet());
    }

    /**
     * The leaves with a name, or empty when there are none.
     *
     * @param name Name in a design.
     */
    public static Optional<ConquestLeaves> named(String name) {
        return Optional.ofNullable(ALL.get(name));
    }
}
