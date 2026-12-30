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

import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * One wood block of Conquest Reforged in one of its states, with its shape as measured from the mod. Only blocks the mod
 * makes for trees are here: logs, their upright cuts, stumps, branches and tips. Two pieces are the same only when they
 * are the same object, so a piece is a cheap key.
 */
public final class ConquestPiece {
    /** Marks where the wood's own full block goes. */
    private static final String FULL_NAME = "";
    private static final double PIXEL = 1 / 16.0;
    /** How much a branch avoids each bracket of a jointed branch where sloped pieces also fit. */
    private static final double JOINT_COST = 1.5;
    private static final String[] TURNS = {"north", "east", "south", "west"};
    /** Names of the jointed branches, 4, 6 and 8 pixels thick. */
    private static final String[] JOINT_NAMES = {"LOG_small_branch", "LOG_branch", "LOG_large_branch"};

    /** The bumps of a stump by its width in pixels. */
    private static final Map<Integer, String> BUMPS = Map.of(
            4, "b 3 7 -0.5 8 7 5.5 8;b 3 7 5 8 8 9.5 8;b 3 9.5 3.5 6.5 8 7.5 8;b 3.5 9 0 6.5 9 4.5 6.5;b 2 10.5 -0.5 9 8.5 3.5 9",
            6, "b 5 8 -0.5 9.5 8 4.5 9.5;b 3.5 11 -0.5 7 10.5 6.5 7;b 3.5 10.5 6 7 8.5 15 7;b 5.5 7.5 -0.5 7.5 7 8 7;"
                    + "b 2 5.5 0 4 4 0 9;b 5 6 6.5 7 9 12 8",
            8, "b 7 8.5 8.5 6.5 8.5 18 8.5;b 6.5 8.5 -0.5 6 8.5 9.5 6;b 6 4 10 9 8 17 8;b 6.5 5.5 3 8.5 5 11.5 8.5;"
                    + "b 5.5 2.5 -1.5 9.5 6.5 4.5 8;b 4 12 -0.5 8 12 7.5 9;b 4 12 6.5 8.5 10 14 9.5;b 4 9 11.5 9.5 9 2.5 13;"
                    + "b 3.5 7 1.5 13 11 1.5 13",
            12, "b 9 7 1 4.5 8.5 17 3.5;b 8 3.5 19.5 5 13 18.5 5;b 8 2 10 10 6.5 23 8.5;b 7.5 2.5 3 9.5 2 11.5 10;"
                    + "b 6 0 1.5 6 2.5 1.5 14;b 6 12.5 3 3 4.5 1.5 0;b 6 14.5 0 11 14 12 11;b 6.5 13 -1 5 13 10.5 11;"
                    + "b 6 14 11.5 11 10.5 22.5 11;b 6.5 10 13.5 12 10 4.5 15.5;b 4.5 5.5 2.5 15.5 14.5 2.5 15.5");
    /** Whole blocks. */
    static final ConquestPiece FULL = new ConquestPiece(FULL_NAME, "axis=y", box(0, 0, 0, 16, 16, 16));
    /** Every jointed branch by thickness, then by its arms, one bit for each side from north on, and 16 for a post. */
    private static final ConquestPiece[][] JOINTS = joints();
    /** Rough versions of upright pieces for the foot of a trunk. */
    static final Map<ConquestPiece, ConquestPiece> STUMPS = new HashMap<>();
    /** Every piece the best fit chooses from, fullest first. */
    static final List<ConquestPiece> CARVED = carved();
    /** For straight sloped pieces, the versions with one more arm to the side. */
    static final Map<ConquestPiece, List<Fork>> FORKS = new HashMap<>();
    /** The pieces a thin branch is chained from in a wood without sloped ones. */
    static final List<Link> LINKS = links();

    private final String name;
    private final String properties;
    private final List<Solid> solids;
    /** Small twigs and bumps, which are drawn but hold nothing. */
    private final List<Solid> trim;
    private final List<Card> cards;
    private final int joint;
    private final int arms;

    private ConquestPiece(String name, String properties, Solid... solids) {
        this(name, properties, List.of(solids), List.of(), List.of(), -1, 0);
    }

    private ConquestPiece(String name, String properties, List<Solid> solids, List<Solid> trim, List<Card> cards, int joint,
                          int arms) {
        this.name = name;
        this.properties = properties;
        this.solids = solids;
        this.trim = trim;
        this.cards = cards;
        this.joint = joint;
        this.arms = arms;
    }

    /**
     * A block of wood in any direction: a box around its centre, in blocks from the cell's lower corner.
     *
     * @param centre The middle.
     * @param axes   Three unit directions square to each other, right-handed.
     * @param half   Half the size along each direction.
     * @param grain  Which direction the bark runs along.
     */
    record Solid(double[] centre, double[][] axes, double[] half, int grain) {
        double distance(double x, double y, double z) {
            double squared = 0;
            for (int i = 0; i < 3; i++) {
                double along = (x - centre[0]) * axes[i][0] + (y - centre[1]) * axes[i][1] + (z - centre[2]) * axes[i][2];
                double beyond = Math.max(0, Math.abs(along) - half[i]);
                squared += beyond * beyond;
            }
            return Math.sqrt(squared);
        }

        /** Whether the box around this one comes within a pixel of the box around another. */
        boolean near(Solid other, int... away) {
            for (int k = 0; k < 3; k++) {
                double reach = PIXEL + 1e-9;
                for (int axis = 0; axis < 3; axis++) {
                    reach += Math.abs(axes[axis][k]) * half[axis] + Math.abs(other.axes[axis][k]) * other.half[axis];
                }
                if (Math.abs(centre[k] - other.centre[k] - away[k]) > reach) {
                    return false;
                }
            }
            return true;
        }

        Solid turned(int quarters) {
            Solid solid = this;
            for (int i = 0; i < quarters; i++) {
                double[] c = solid.centre;
                double[][] next = new double[3][];
                for (int axis = 0; axis < 3; axis++) {
                    double[] a = solid.axes[axis];
                    next[axis] = new double[]{-a[2], a[1], a[0]};
                }
                solid = new Solid(new double[]{1 - c[2], c[1], c[0]}, next, solid.half, solid.grain);
            }
            return solid;
        }
    }

    /**
     * A flat upright picture of twigs, one block wide.
     *
     * @param number Which of the wood's twig pictures.
     * @param at     Its middle, then half its width as a direction, then half its height, all in pixels.
     */
    private record Card(int number, double... at) {
        Card turned(int quarters) {
            double[] a = at;
            for (int i = 0; i < quarters; i++) {
                a = new double[]{16 - a[2], a[1], a[0], -a[5], a[4], a[3], a[6]};
            }
            return new Card(number, a);
        }
    }

    /**
     * One drawn face.
     *
     * @param corners Four corners, x y z each, in blocks from the cell's lower corner.
     * @param uvs     Texture position of each corner, from 0 to 1.
     * @param normal  Direction the face looks.
     * @param twig    Which twig picture it shows, or 0 for bark.
     */
    public record Face(float[] corners, float[] uvs, float[] normal, int twig) {
    }

    /**
     * An arm a straight sloped piece can grow.
     *
     * @param at    Where the arm ends, in half blocks from the cell's lower corner.
     * @param piece The piece with that arm.
     */
    record Fork(int[] at, ConquestPiece piece) {
    }

    /**
     * A piece as one step of a thin branch. Ends are counted in half blocks from the cell's lower corner.
     *
     * @param sizes     The piece about 4, 6 and 8 pixels thick; the thickest there is stands in for missing ones.
     * @param stem      The 4 and 6 pixel pieces that also reach back past the start, or null.
     * @param tip       The tapering piece for a branch's upper end, or null.
     * @param twigs     The 4 pixel piece with side twigs.
     * @param from      Lower end, or either end of a level piece.
     * @param to        The other end.
     * @param cost      How much to avoid the piece; below 0 it is preferred.
     * @param last      Whether a branch can only end with it.
     * @param fromJoint Whether a jointed piece has to come before the start, as this end is an arm.
     * @param toJoint   The same for the other end.
     */
    record Link(ConquestPiece[] sizes, ConquestPiece @Nullable [] stem, @Nullable ConquestPiece tip, List<ConquestPiece> twigs,
                int[] from, int[] to, double cost, boolean last, boolean fromJoint, boolean toJoint) {
        Link(ConquestPiece thin, ConquestPiece thick, int[] from, int[] to, double cost) {
            this(new ConquestPiece[]{thin, thick, thick}, null, null, List.of(), from, to, cost, false, false, false);
        }

        boolean joint() {
            return sizes[0].joint >= 0;
        }

        /** Whether it is a branch end that splits into twigs. */
        boolean twigTip() {
            return last && cost == TWIGGED;
        }
    }

    /**
     * A jointed branch, which the game shapes by its neighbours.
     *
     * @param size 0, 1 or 2 for 4, 6 or 8 pixels.
     * @param arms One bit for each side with another jointed branch: 1 north, 2 east, 4 south, 8 west.
     * @param post Whether the block below is a jointed branch or a full block.
     */
    static ConquestPiece joint(int size, int arms, boolean post) {
        return JOINTS[size][arms + (post ? 16 : 0)];
    }

    /**
     * Thickness of a jointed branch as in {@link #joint}, or -1 for any other piece.
     */
    int jointSize() {
        return joint;
    }

    /** Whether one more arm leaves a jointed branch reaching everywhere it did. */
    boolean takesArm() {
        return joint >= 0 && (arms >= 16 || Integer.bitCount(arms) > 1);
    }

    /**
     * The block and its state for a wood, or null while no wood is picked.
     *
     * @param wood Wood the piece is made of.
     */
    @Nullable String state(ConquestWood wood) {
        if (wood.name().isEmpty()) {
            return null;
        }
        String block = name.equals(FULL_NAME) ? wood.full()
                : "conquest:" + name.replace("LOG", wood.name() + "_log").replace("BRANCH", wood.sloped() + "_branch");
        return block + "[" + properties + "]";
    }

    boolean full() {
        return this == FULL;
    }

    /**
     * Whether it is a full block, pillar or quarter, which stands on another of itself.
     */
    public boolean upright() {
        return full() || name.startsWith("LOG_") && joint < 0;
    }

    /**
     * Distance in blocks from a point to the wood, 0 inside it.
     */
    double distance(double x, double y, double z) {
        double best = Double.POSITIVE_INFINITY;
        for (Solid solid : solids) {
            best = Math.min(best, solid.distance(x, y, z));
        }
        return best;
    }

    /**
     * Whether this piece and another one touch, give or take a pixel.
     *
     * @param other The other piece.
     * @param dx    Blocks from this piece's cell to the other's.
     */
    boolean touches(ConquestPiece other, int dx, int dy, int dz) {
        return reaches(other, dx, dy, dz) || other.reaches(this, -dx, -dy, -dz);
    }

    /** Whether a point on this piece lies on the other one; each side has points the other's miss. */
    private boolean reaches(ConquestPiece other, int dx, int dy, int dz) {
        for (Solid solid : solids) {
            // Blocks square to the grid are settled by their outlines; the rest only when those come close.
            boolean near = false;
            for (Solid beside : other.solids) {
                if (solid.near(beside, dx, dy, dz)) {
                    if (solid.grain == 1 && beside.grain == 1) {
                        return true;
                    }
                    near = true;
                }
            }
            if (!near) {
                continue;
            }
            int[] steps = new int[3];
            for (int i = 0; i < 3; i++) {
                steps[i] = (int) Math.ceil(solid.half[i] * 2 / (2 * PIXEL));
            }
            double[] at = new double[3];
            for (int i = 0; i < (steps[0] + 1) * (steps[1] + 1) * (steps[2] + 1); i++) {
                int[] step = {i % (steps[0] + 1), i / (steps[0] + 1) % (steps[1] + 1), i / (steps[0] + 1) / (steps[1] + 1)};
                for (int k = 0; k < 3; k++) {
                    at[k] = solid.centre[k];
                    for (int axis = 0; axis < 3; axis++) {
                        at[k] += solid.axes[axis][k] * solid.half[axis] * (2.0 * step[axis] / steps[axis] - 1);
                    }
                }
                if (other.distance(at[0] - dx, at[1] - dy, at[2] - dz) <= PIXEL) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The faces that draw this piece.
     */
    public List<Face> faces() {
        List<Face> faces = new ArrayList<>();
        solids.forEach(solid -> addFaces(faces, solid));
        trim.forEach(solid -> addFaces(faces, solid));
        for (Card card : cards) {
            double[] a = card.at;
            float[] corners = new float[12];
            float[] back = new float[12];
            float[] uvs = {0, 1, 1, 1, 1, 0, 0, 0};
            float[] backUvs = {0, 1, 0, 0, 1, 0, 1, 1};
            for (int corner = 0; corner < 4; corner++) {
                int side = corner == 0 || corner == 3 ? -1 : 1;
                int up = corner < 2 ? -1 : 1;
                for (int k = 0; k < 3; k++) {
                    float at = (float) ((a[k] + side * a[3 + k] * (k == 1 ? 0 : 1) + (k == 1 ? up * a[6] : 0)) * PIXEL);
                    corners[corner * 3 + k] = at;
                    back[(4 - corner) % 4 * 3 + k] = at;
                }
            }
            double width = Math.hypot(a[3], a[5]);
            float nx = (float) (-a[5] / width);
            float nz = (float) (a[3] / width);
            faces.add(new Face(corners, uvs, new float[]{nx, 0, nz}, card.number));
            faces.add(new Face(back, backUvs, new float[]{-nx, 0, -nz}, card.number));
        }
        return faces;
    }

    private static void addFaces(List<Face> faces, Solid solid) {
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3;
            int v = (axis + 2) % 3;
            for (int side = -1; side <= 1; side += 2) {
                int[][] order = side > 0 ? new int[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}
                        : new int[][]{{-1, -1}, {-1, 1}, {1, 1}, {1, -1}};
                float[] corners = new float[12];
                float[] uvs = new float[8];
                int down = v == solid.grain ? v : u == solid.grain ? u : v;
                int across = down == v ? u : v;
                for (int corner = 0; corner < 4; corner++) {
                    double[] signs = new double[3];
                    signs[axis] = side;
                    signs[u] = order[corner][0];
                    signs[v] = order[corner][1];
                    for (int k = 0; k < 3; k++) {
                        double at = solid.centre[k];
                        for (int a = 0; a < 3; a++) {
                            at += solid.axes[a][k] * solid.half[a] * signs[a];
                        }
                        corners[corner * 3 + k] = (float) at;
                    }
                    uvs[corner * 2] = place(solid, across, signs[across]);
                    uvs[corner * 2 + 1] = 1 - place(solid, down, signs[down]);
                }
                float[] normal = new float[3];
                for (int k = 0; k < 3; k++) {
                    normal[k] = (float) (solid.axes[axis][k] * side);
                }
                faces.add(new Face(corners, uvs, normal, 0));
            }
        }
    }

    private static float place(Solid solid, int axis, double sign) {
        double[] a = solid.axes[axis];
        double middle = Math.abs(a[0]) + Math.abs(a[1]) + Math.abs(a[2]) < 1.001
                ? solid.centre[0] * Math.abs(a[0]) + solid.centre[1] * Math.abs(a[1]) + solid.centre[2] * Math.abs(a[2]) : 0.5;
        // Bars that lie outside their own block take the bark from inside it.
        double half = Math.min(solid.half[axis], 0.5);
        return (float) (Math.clamp(middle, half, 1 - half) + half * sign);
    }

    private static Solid box(double x0, double y0, double z0, double x1, double y1, double z1) {
        return new Solid(new double[]{(x0 + x1) / 2 * PIXEL, (y0 + y1) / 2 * PIXEL, (z0 + z1) / 2 * PIXEL},
                new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}},
                new double[]{(x1 - x0) / 2 * PIXEL, (y1 - y0) / 2 * PIXEL, (z1 - z0) / 2 * PIXEL}, 1);
    }

    /**
     * A straight bar between two points, all in pixels.
     */
    private static Solid bar(double width, double x0, double y0, double z0, double x1, double y1, double z1) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double flat = Math.hypot(dx, dz);
        double[] along = {dx / length, dy / length, dz / length};
        double[] side = flat < 1e-6 ? new double[]{1, 0, 0} : new double[]{dz / flat, 0, -dx / flat};
        double[] up = {along[1] * side[2] - along[2] * side[1], along[2] * side[0] - along[0] * side[2],
                along[0] * side[1] - along[1] * side[0]};
        return new Solid(new double[]{(x0 + x1) / 2 * PIXEL, (y0 + y1) / 2 * PIXEL, (z0 + z1) / 2 * PIXEL},
                new double[][]{side, up, along}, new double[]{width / 2 * PIXEL, width / 2 * PIXEL, length / 2 * PIXEL}, 2);
    }

    /**
     * Adds twigs and bumps to a piece, measured before turning.
     *
     * @param text "b width x0 y0 z0 x1 y1 z1" for each bar and "c picture x y z ux uy uz height" for each picture,
     *             in pixels, with ; between them.
     * @param dx   How far to shift them along x, and along z by dz.
     */
    private ConquestPiece with(String text, int quarters, double dx, double dz) {
        List<Solid> bars = new ArrayList<>();
        List<Card> pictures = new ArrayList<>();
        for (String part : text.split(";")) {
            String[] words = part.split(" ");
            double[] n = Arrays.stream(words).skip(1).mapToDouble(Double::parseDouble).toArray();
            if (words[0].equals("b")) {
                bars.add(bar(n[0], n[1] + dx, n[2], n[3] + dz, n[4] + dx, n[5], n[6] + dz).turned(quarters));
            } else {
                pictures.add(new Card((int) n[0], Arrays.copyOfRange(n, 1, 8)).turned(quarters));
            }
        }
        return new ConquestPiece(name, properties, solids, bars, pictures, joint, arms);
    }

    private static List<ConquestPiece> carved() {
        List<ConquestPiece> all = new ArrayList<>();
        all.add(FULL);
        int[] layers = {2, 4, 8, 12};
        for (int i = 3; i >= 0; i--) {
            int t = layers[i];
            if (i > 0) {
                all.add(pillar(i, t));
            }
            for (int q = 0; q < 4; q++) {
                all.add(quarter(q, i + 1, t));
            }
        }
        all.add(pillar(4, 6));
        for (int q = 0; q < 4; q++) {
            all.add(quarter(q, 5, 6));
        }
        return List.copyOf(all);
    }

    private static ConquestPiece pillar(int layer, int width) {
        Solid post = box(8 - width / 2.0, 0, 8 - width / 2.0, 8 + width / 2.0, 16, 8 + width / 2.0);
        ConquestPiece pillar = new ConquestPiece("LOG_pillar", "down=false,layer=" + layer, post);
        STUMPS.put(pillar, new ConquestPiece("LOG_stump", "down=false,layer=" + layer, post).with(BUMPS.get(width), 0, 0, 0));
        return pillar;
    }

    private static ConquestPiece quarter(int q, int layer, int width) {
        String properties = "down=false,facing=" + TURNS[q] + ",layer=" + layer;
        Solid post = box(16 - width, 0, 16 - width, 16, 16, 16);
        ConquestPiece quarter = turned("LOG_vertical_quarter", properties, q, post);
        if (width > 2) {
            double shift = 8 - width / 2.0;
            STUMPS.put(quarter, turned("LOG_vertical_quarter_stump", properties, q, post).with(BUMPS.get(width), q, shift, shift));
        }
        return quarter;
    }

    private static ConquestPiece[][] joints() {
        ConquestPiece[][] all = new ConquestPiece[3][32];
        for (int size = 0; size < 3; size++) {
            int half = size + 2;
            Solid post = box(8 - half, 0, 8 - half, 8 + half, 16, 8 + half);
            for (int arms = 0; arms < 32; arms++) {
                List<Solid> solids = new ArrayList<>();
                boolean elbow = Integer.bitCount(arms) == 1 && arms < 16;
                if (arms >= 16 || arms == 0) {
                    solids.add(post);
                }
                for (int q = 0; q < 4; q++) {
                    if ((arms >> q & 1) == 0) {
                        continue;
                    }
                    // A lone arm with no post turns up into the block above.
                    solids.add(box(8 - half, 16 - 2 * half, 0, 8 + half, 16, elbow ? 2 : 8 + half).turned(q));
                    if (elbow) {
                        Solid bend = switch (size) {
                            case 0 -> bar(4, 8, 14, 0.6, 8, 17.6, 9.2);
                            case 1 -> bar(6, 8, 12.3, 2.7, 8, 18.5, 8.9);
                            default -> bar(8, 8, 10.9, 1.2, 8, 18.9, 9.2);
                        };
                        solids.add(bend.turned(q));
                    } else if (arms >= 16) {
                        solids.add(bar(2 * half - 1, 8, 13.5 - 3 * half, 6.5, 8, 15.5 - 1.5 * half, 1).turned(q));
                    }
                }
                String properties = "east=" + (arms >> 1 & 1) + ",north=" + (arms & 1) + ",south=" + (arms >> 2 & 1)
                        + ",up=" + (arms >> 4) + ",west=" + (arms >> 3 & 1);
                all[size][arms] = new ConquestPiece(JOINT_NAMES[size], properties.replace("=1", "=true").replace("=0", "=false"),
                        List.copyOf(solids), List.of(), List.of(), size, arms);
            }
        }
        return all;
    }

    private static ConquestPiece turned(String name, String properties, int quarters, Solid... solids) {
        Solid[] turned = new Solid[solids.length];
        for (int i = 0; i < solids.length; i++) {
            turned[i] = solids[i].turned(quarters);
        }
        return new ConquestPiece(name, properties, turned);
    }

    private static int[] turned(int quarters, int x, int y, int z) {
        for (int i = 0; i < quarters; i++) {
            int old = x;
            x = 2 - z;
            z = old;
        }
        return new int[]{x, y, z};
    }

    private static List<Link> logLinks() {
        List<Link> links = new ArrayList<>();
        int[] bottom = {1, 0, 1};
        int[] top = {1, 2, 1};
        links.add(jointed(0, false, bottom, top, false, false));
        for (int q = 0; q < 4; q++) {
            int[] side = turned(q, 1, 2, 0);
            links.add(jointed(1 << q, true, bottom, side, true, true));
            links.add(jointed(1 << q, false, side, top, true, false));
            links.add(jointed(1 << q | 1 << (q + 1) % 4, false, side, turned(q + 1, 1, 2, 0), true, true));
            if (q < 2) {
                links.add(jointed(5 << q, false, side, turned(q + 2, 1, 2, 0), true, true));
            }
            links.add(new Link(quarter(q, 2, 4), quarter(q, 5, 6), turned(q, 2, 0, 2), turned(q, 2, 2, 2), 0));
            // Jointed branches never reach for a trunk, so a post against it takes them on above or below.
            links.add(new Link(quarter(q, 3, 8), quarter(q, 3, 8), bottom, top, 0.6));
        }
        return links;
    }

    private static Link jointed(int arms, boolean post, int[] from, int[] to, boolean fromJoint, boolean toJoint) {
        return new Link(new ConquestPiece[]{joint(0, arms, post), joint(1, arms, post), joint(2, arms, post)}, null, null,
                List.of(), from, to, arms == 0 ? 0 : JOINT_COST, false, fromJoint, toJoint);
    }

    private static List<Link> links() {
        List<Link> links = logLinks();
        for (int q = 0; q < 4; q++) {
            String facing = "facing=" + TURNS[(q + 2) % 4];
            for (int high = 0; high < 2; high++) {
                String type = high == 0 ? "bottom" : "top";
                int y = 2 * high;
                double low = 12 * high;
                ConquestPiece thin = turned("BRANCH_flat", facing + ",toggle=1,type=" + type, q, box(6, low, 0, 10, low + 4, 16));
                ConquestPiece thick = turned("thick_BRANCH_flat", facing + ",toggle=1,type=" + type, q,
                        box(5, 10 * high, 0, 11, 10 * high + 6, 16));
                if (q < 2) {
                    links.add(new Link(thin, thick, turned(q, 1, y, 0), turned(q, 1, y, 2), 0));
                    links.add(new Link(thin, thick, turned(q, 1, y, 0), turned(q, 1, y, 1), 0.4));
                    links.add(new Link(thin, thick, turned(q, 1, y, 1), turned(q, 1, y, 2), 0.4));
                }
                // The versions with a stem reach into a post in the block before.
                links.add(new Link(turned("BRANCH_flat", facing + ",toggle=2,type=" + type, q, box(6, low, 0, 10, low + 4, 16),
                        bar(4, 8, low - 1, -6.5, 8, low + 2, 1)),
                        turned("thick_BRANCH_flat", facing + ",toggle=2,type=" + type, q, box(5, 10 * high, 0, 11, 10 * high + 6, 16),
                                bar(6, 8, 10 * high, -6.5, 8, 10 * high + 3, 1)),
                        turned(q, 1, y, -1), turned(q, 1, y, 2), 0));
            }
            slope(links, facing, q, "22", 1, ",toggle=1,type=bottom", new double[]{8, 1.8, -1, 8, 8, 16},
                    new double[]{8, 1.8, -0.9, 8, 9, 16}, ",toggle=3,type=bottom", ",toggle=2,type=bottom", null, null,
                    new int[]{1, 0, 0}, new int[]{1, 1, 2}, 2, "b 1.5 7.5 5 9 -2 14 9;b 1 2 10 8.5 2 16.5 6;"
                            + "b 1 -1.5 14 8.5 -1.5 19 13.5;b 1 9.5 6.5 6.5 12 12.5 6.5;c 4 -7 25 18.5 -5.5 0 5.5 7;"
                            + "c 6 -5.5 24 3 7.5 0 3 8;c 5 19 20 10 7.5 0 3 8");
            slope(links, facing, q, "22", 1, ",toggle=1,type=top", new double[]{8, 8.1, 0, 8, 14.2, 16.8},
                    new double[]{8, 7, 0, 8, 13.6, 16.4}, null, null, null, null, new int[]{1, 1, 0}, new int[]{1, 2, 2}, 2,
                    "b 1.5 8 9 6 -1.5 18 6;b 1 1.5 16 5.5 6.5 21 5.5;b 1 9.5 14 13.5 12 20.5 13.5;b 1 -7 20.5 6 -1 18 6;"
                            + "c 4 -12.5 26 11.5 -5.5 0 5.5 6;c 5 13 26 2.5 7.5 0 -3 6;c 6 19 24.5 16.5 7.5 0 3 4.5");
            slope(links, facing, q, "22_corner", 1, ",toggle=1,type=bottom", new double[]{-0.4, -0.3, -0.5, 16.2, 8, 16.2},
                    new double[]{-0.4, -0.3, -0.5, 16.2, 8, 16.2}, null, null, null, null, new int[]{0, 0, 0},
                    new int[]{2, 1, 2}, 2, "b 1.5 3 14 17 10 5 10.5;b 1 4 16.5 12.5 5.5 10 14;b 1 6.5 19 20 3 14 16.5;"
                            + "b 1 11.5 12.5 5.5 9.5 6.5 7.5;c 4 6.5 25 27.5 0 0 -8 7;c 5 -3.5 24 15.5 -7.5 0 3 8;"
                            + "c 5 18.5 20 3.5 -7.5 0 3 8");
            slope(links, facing, q, "22_corner", 1, ",toggle=1,type=top", new double[]{-0.4, 7.7, -0.5, 16.2, 16, 16.2},
                    new double[]{-0.4, 7.7, -0.5, 16.2, 16, 16.2}, null, null, null, null, new int[]{0, 1, 0},
                    new int[]{2, 2, 2}, 2, "b 1 8 23.5 5.5 11 18.5 2;b 1 9 22 13.5 10.5 15.5 11.5;b 1.5 13.5 20.5 0 7 11.5 6.5;"
                            + "b 1 17.5 23 -4 13 20.5 0.5;c 5 6 26 20.5 -3 0 7.5 4.5;c 5 1 28.5 8 -7.5 0 3 6;"
                            + "c 4 25.5 28.5 -4 -8 0 0 6");
            slope(links, facing, q, "45", 1, ",toggle=1", new double[]{8, -1.3, -1.3, 8, 17.5, 17.5},
                    new double[]{8, -1.3, -1.3, 8, 17.5, 17.5}, ",toggle=4", ",toggle=2", "45",
                    new double[]{8, 0, 0, 8, 19, 18.3}, new int[]{1, 0, 0}, new int[]{1, 2, 2}, 3,
                    "b 2 20 6.5 3 9 1.5 3;b 1 7 8 10 -1 16.5 10;b 1 20 6 3.5 24.5 17 3.5;c 4 -6 24 15.5 5.5 0 -5.5 8;"
                            + "c 5 29 24 -2 -5.5 0 5.5 8;c 6 18 24 14.5 -8 0 0 8");
            forks(links.getLast(), facing, q);
            slope(links, facing, q, "45_corner", 1, ",toggle=1", new double[]{-1, -1, -1, 16.8, 17.2, 16.9},
                    new double[]{-1, -1, -1, 16.8, 17.2, 16.9}, ",toggle=3", ",toggle=2", "45_corner",
                    new double[]{0, 0, 0, 18, 19, 18}, new int[]{0, 0, 0}, new int[]{2, 2, 2}, 2,
                    "b 2 9.5 9 8 18 17.5 -0.5;b 1 17.5 17.5 -0.5 20.5 27 -0.5;b 2 1.5 2.5 1.5 0.5 11 13.5;"
                            + "b 1 1 11 12.5 -1.5 20.5 14.5;b 1 0 13.5 13 5.5 19 19;c 6 -7.5 28 20.5 5.5 0 -5.5 8;"
                            + "c 5 6.5 26.5 26.5 -1 0 -8 8;c 4 28 33.5 -0.5 -8 0 0 8");
            slope(links, facing, q, "67", 1, ",toggle=1", new double[]{8, -1.3, -1.2, 8, 19.7, 10.2},
                    new double[]{8, -1.3, -1.2, 8, 19.7, 10.2}, ",toggle=2", ",toggle=3", "67",
                    new double[]{8, 0, 0, 8, 23, 12}, new int[]{1, 0, 0}, new int[]{1, 2, 1}, 3,
                    "b 1.5 8 9 6 -1.5 18 6;b 1.5 8 6 3.5 8 9.5 12.5;b 1 -1 17.5 5.5 -1 24 3;b 1 -1 21 4.5 -1 26 9.5;"
                            + "b 1 8 9 12 8 14 17;b 1 9.5 4 2 14.5 9 2;c 6 -7 28.5 14.5 -5.5 0 5.5 3;"
                            + "c 4 -8.5 27.5 0 7.5 0 3 4.5;c 4 10.5 20.5 22 3 0 7.5 8;c 5 21 16.5 5.5 7.5 0 3 8");
            slope(links, facing, q, "67", 2, ",toggle=5", new double[]{8, -1.3, 6.8, 8, 19.7, 18.2},
                    new double[]{8, -1.3, 6.8, 8, 19.7, 18.2}, null, null, null, null, new int[]{1, 0, 1}, new int[]{1, 2, 2}, 6,
                    "b 1.5 8 9 13.5 17.5 18 13.5;b 1 17 17.5 13 17 24 10.5;b 1 17 21 12 17 26 17;b 1 6.5 4 11.5 1.5 9 11.5;"
                            + "c 6 23 28.5 22 5.5 0 5.5 3;c 4 24.5 27.5 7.5 7.5 0 -3 4.5;c 4 -5 16.5 15 7.5 0 -3 8");
            slope(links, facing, q, "67_corner", 1, ",toggle=1", new double[]{0, 0, 0, 9, 17, 9},
                    new double[]{0, 0, 0, 9, 17, 9}, ",toggle=5", ",toggle=3", "67_corner",
                    new double[]{0, 0, 0, 12, 23, 12}, new int[]{0, 0, 0}, new int[]{1, 2, 1}, 2,
                    "b 1.5 -1 18 12 5.5 9 5.5;b 1.5 10 9.5 10 4 6 3.5;b 1 -3 24 10 -1 17.5 12;b 1 1.5 26 14.5 -2 21 11;"
                            + "b 1 13 14 13 10 9 10;b 1 7.5 9 -2 4 4 1.5;c 6 1 28.5 22.5 0 0 -8 3;"
                            + "c 5 -10.5 27.5 13 -7.5 0 3 4.5;c 4 19 20.5 15.5 -7.5 0 -3 8;c 5 14.5 16.5 -4 -7.5 0 3 8");
            slope(links, facing, q, "67_corner", 2, ",toggle=3", new double[]{7.5, 0.4, 7.5, 18, 19.1, 17.9},
                    new double[]{7.5, 0.4, 7.5, 18, 19.1, 17.9}, null, null, null, null, new int[]{1, 0, 1},
                    new int[]{2, 2, 2}, 4, "b 1.5 20 18 7 13.5 9 13.5;b 1.5 18 9.5 18 11.5 6 12;b 1 18 24 5 20 17.5 7;"
                            + "b 1 22.5 26 9.5 19 21 6;b 1 21 14 21 18 9 18;b 1 6 9 15.5 9.5 4 12;c 6 30.5 28.5 9 -8 0 0 3;"
                            + "c 5 21 27.5 -2.5 -3 0 7.5 4.5;c 4 23.5 20.5 27 -3 0 -7.5 8;c 5 4 16.5 22.5 -3 0 7.5 8");
            tips(links, facing, q);
        }
        return List.copyOf(links);
    }

    /** The arms of a 45 degree piece go up to its left and right. The thick version numbers them the other way round. */
    private static void forks(Link link, String facing, int q) {
        int[] right = turned(q, 2, 2, 1);
        int[] left = turned(q, 0, 2, 1);
        for (int size = 0; size < 2; size++) {
            String name = (size == 0 ? "" : "thick_") + "diagonal_BRANCH_45_connector";
            int width = 4 + 2 * size;
            Solid stem = bar(width, 8, -1.3, -1.3, 8, 17.5, 17.5);
            Solid toRight = bar(width, 8, 8, 7.8, 17.5, 17.5, 7.8);
            Solid toLeft = bar(width, 8, 8, 7.8, -1.5, 17.5, 7.8);
            String properties = "down=false," + facing + ",toggle=";
            ConquestPiece both = turned(name, properties + 1, q, stem, toRight, toLeft);
            ConquestPiece one = turned(name, properties + (2 + size), q, stem, toRight);
            ConquestPiece other = turned(name, properties + (3 - size), q, stem, toLeft);
            FORKS.put(link.sizes[size], List.of(new Fork(right, one), new Fork(left, other)));
            FORKS.put(link.twigs.getFirst(), FORKS.get(link.sizes[0]));
            FORKS.put(one, List.of(new Fork(left, both)));
            FORKS.put(other, List.of(new Fork(right, both)));
        }
    }

    /** The pieces only a branch's end can be: steep tapers, and tips that split into twigs. */
    private static void tips(List<Link> links, String facing, int q) {
        String down = "down=false," + facing + ",toggle=1";
        end(links, turned("thin_diagonal_BRANCH_75", down, q, bar(2, 8, 0.5, 0, 8, 23.5, 7.5)), null, q,
                new int[]{1, 0, 0}, new int[]{1, 3, 1}, 0);
        end(links, turned("thin_diagonal_BRANCH_81", down, q, bar(2, 8, 0.5, 0.5, 8, 24.5, 6)), null, q,
                new int[]{1, 0, 0}, new int[]{1, 3, 0}, 0);
        end(links, turned("thin_diagonal_BRANCH_75_corner", down, q, bar(2, 0, 0, 0, 8, 23, 8)), null, q,
                new int[]{0, 0, 0}, new int[]{1, 3, 1}, 0);
        end(links, turned("thin_diagonal_BRANCH_81_corner", down, q, bar(2, -0.5, -0.5, -0.5, 5, 24.5, 5)), null, q,
                new int[]{0, 0, 0}, new int[]{0, 3, 0}, 0);
        String stem = "down=false," + facing + ",toggle=2";
        String twigs = "b 2 7 1.5 5.5 -4 6.5 5.5;b 1 17 16 12.5 8.5 7.5 12.5;b 1 -4 6 6 -8.5 17 6;b 2 8 0.5 9.5 8 15 15.5;"
                + "c 4 22 23.5 18 -5.5 0 -5.5 8;c 5 -13 24 0.5 -5.5 0 -5.5 8;c 4 8 23 23 0 0 -8 8";
        Solid main = bar(3, 8, 1.5, -0.5, 8, 1.5, 10.5);
        end(links, turned("BRANCH_tip", down, q, main).with(twigs, q, 0, 0),
                turned("BRANCH_tip", stem, q, main, bar(3.5, 8, -1.5, -6.5, 8, 1.5, 0.5)).with(twigs, q, 0, 0), q,
                new int[]{1, 0, 0}, new int[]{1, 1, 2}, TWIGGED);
        twigs = "b 2 -5 6.5 12 2.5 1.5 4.5;b 1 15 16 2 9 7.5 8;b 1 -8 17 15.5 -4.5 6 12;b 2 10.5 15 10.5 6.5 0.5 6.5;"
                + "c 4 22.5 23.5 2 8 0 0 8;c 5 -15 24 15 8 0 0 8;c 4 16 23 16 5.5 0 5.5 8";
        main = bar(3, -0.5, 1.5, -0.5, 7, 1.5, 7);
        end(links, turned("BRANCH_tip_45", down, q, main).with(twigs, q, 0, 0),
                turned("BRANCH_tip_45", stem, q, main, bar(3, -7, -2.5, -7, 0, 1.5, 0)).with(twigs, q, 0, 0), q,
                new int[]{0, 0, 0}, new int[]{2, 1, 2}, TWIGGED);
        twigs = "b 2 6.5 16 3.5 -2 16 3.5;b 1 15 17 7.5 8.5 14.5 7.5;b 1 -1.5 16 3.5 -11.5 11.5 3.5;b 2 8 8.5 16.5 8 15 9.5;"
                + "c 7 20.5 19.5 13 -5.5 0 -5.5 8;c 8 -16.5 19.5 -1.5 -5.5 0 -5.5 8;c 7 8 11 24 0 0 -8 8";
        main = bar(3, 8, 17.5, -0.5, 8, 14.5, 7.5);
        Solid level = bar(3, 8, 14.5, 6.5, 8, 14.5, 10.5);
        end(links, turned("BRANCH_tip_2", facing + ",toggle=1", q, main, level).with(twigs, q, 0, 0),
                turned("BRANCH_tip_2", facing + ",toggle=2", q, main, level, bar(3, 8, 17.5, -8.5, 8, 17.5, 0)).with(twigs, q, 0, 0),
                q, new int[]{1, 2, 0}, new int[]{1, 1, 2}, TWIGGED);
        twigs = "b 1 10.5 17 0.5 6 14.5 5;b 1 -11.5 11.5 16.5 -4 16 9.5;b 2 7 15 7 11.5 8.5 11.5;b 2 -4.5 16 9.5 1.5 16 3.5;"
                + "c 8 -18.5 19.5 16.5 -8 0 0 8;c 7 17 11 17 5.5 0 5.5 8;c 7 18 20 0.5 8 0 0 8";
        main = bar(3, -0.5, 17.5, -0.5, 5, 14.5, 5.5);
        level = bar(3, 4.5, 14.5, 5, 7.5, 14.5, 7.5);
        end(links, turned("BRANCH_tip_2_45", facing + ",toggle=1", q, main, level).with(twigs, q, 0, 0),
                turned("BRANCH_tip_2_45", facing + ",toggle=2", q, main, level, bar(3, -7, 17.5, -7, 0, 17.5, 0)).with(twigs, q, 0, 0),
                q, new int[]{0, 2, 0}, new int[]{2, 1, 2}, TWIGGED);
    }

    /** How much a tip with twigs is preferred to an end cut off square. */
    private static final double TWIGGED = -0.4;

    private static void end(List<Link> links, ConquestPiece piece, @Nullable ConquestPiece stem, int q, int[] from, int[] to,
                            double cost) {
        links.add(new Link(new ConquestPiece[]{piece, piece, piece}, stem == null ? null : new ConquestPiece[]{stem, stem}, null,
                List.of(), turned(q, from[0], from[1], from[2]), turned(q, to[0], to[1], to[2]), cost, true, false, false));
    }

    /**
     * Adds one sloped piece in its thicknesses, measured facing south and turned.
     *
     * @param thickToggle The toggle of the 6 pixel version, which numbers them differently.
     * @param thin        Ends of the 4 pixel bar in pixels.
     * @param thick       Ends of the 6 pixel bar.
     * @param stem        State of the 4 pixel version that reaches back past its start, or null.
     * @param thickStem   The same for 6 pixels.
     * @param tip         Ending of the tapering version's name, or null.
     * @param tipEnds     Its ends in pixels.
     * @param twigToggle  The toggle of the 4 pixel version with side twigs.
     * @param twigs       Its twigs, as {@link #with} reads them.
     */
    private static void slope(List<Link> links, String facing, int q, String ending, int thickToggle, String state,
                              double[] thin, double[] thick, @Nullable String stem, @Nullable String thickStem,
                              @Nullable String tip, double @Nullable [] tipEnds, int[] from, int[] to, int twigToggle,
                              String twigs) {
        String down = ending.startsWith("22") ? "" : "down=false,";
        String thickState = state.replaceFirst("toggle=.", "toggle=" + thickToggle);
        ConquestPiece[] stems = stem == null ? null : new ConquestPiece[]{
                sloped("diagonal_BRANCH_", ending, down + facing + stem, q, 4, back(thin)),
                sloped("thick_diagonal_BRANCH_", ending, down + facing + thickStem, q, 6, back(thick))};
        if (ending.equals("45") && stems != null) {
            // The mod's thick one carries a leafy side twig.
            stems[1] = stems[0];
        }
        ConquestPiece plain = sloped("diagonal_BRANCH_", ending, down + facing + state, q, 4, thin);
        ConquestPiece broad = sloped("thick_diagonal_BRANCH_", ending, down + facing + thickState, q, 6, thick);
        ConquestPiece twigged = sloped("diagonal_BRANCH_", ending,
                down + facing + state.replaceFirst("toggle=.", "toggle=" + twigToggle), q, 4, thin).with(twigs, q, 0, 0);
        links.add(new Link(new ConquestPiece[]{plain, broad, broad}, stems,
                tip == null ? null : sloped("thin_diagonal_BRANCH_", tip, down + facing + ",toggle=1", q, 2, tipEnds),
                List.of(twigged), turned(q, from[0], from[1], from[2]), turned(q, to[0], to[1], to[2]), 0, false, false, false));
    }

    /** The stem versions start 5 pixels further back. */
    private static double[] back(double[] ends) {
        double length = Math.sqrt(Math.pow(ends[3] - ends[0], 2) + Math.pow(ends[4] - ends[1], 2) + Math.pow(ends[5] - ends[2], 2));
        double[] longer = ends.clone();
        for (int i = 0; i < 3; i++) {
            longer[i] -= (ends[i + 3] - ends[i]) / length * 5;
        }
        return longer;
    }

    private static ConquestPiece sloped(String start, String ending, String properties, int q, double width, double[] e) {
        return turned(start + ending, properties, q, bar(width, e[0], e[1], e[2], e[3], e[4], e[5]));
    }
}
