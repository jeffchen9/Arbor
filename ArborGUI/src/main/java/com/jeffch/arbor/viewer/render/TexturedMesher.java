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

package com.jeffch.arbor.viewer.render;

import com.jeffch.arbor.shape.*;
import com.jeffch.arbor.viewer.minecraft.*;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;

/**
 * Builds textured triangle meshes per shape class from real block models. Each vertex holds position (3),
 * normal (3), atlas UV (2) and tint colour (3). A zero normal marks a quad without directional shading. Ambient
 * occlusion on full blocks and leaves is baked into the tint.
 */
public final class TexturedMesher {
    public static final int FLOATS_PER_VERTEX = 11;
    /**
     * The shape classes that darken their neighbors' corners, as in Minecraft: full blocks and leaves.
     */
    public static final Set<ShapeClass> OCCLUDERS = Set.copyOf(EnumSet.of(ShapeClass.FULL, ShapeClass.LEAVES));
    private static final int[] QUAD_TRIANGLES = {0, 1, 2, 0, 2, 3};
    private static final int[] FLIPPED_TRIANGLES = {1, 2, 3, 1, 3, 0};
    private static final float[] NO_OCCLUSION = {1f, 1f, 1f, 1f};
    /**
     * Light lost at a vertex for each of the four blocks around it that occludes.
     */
    private static final float OCCLUSION_STEP = 0.2f;
    private static final float[] WHITE = {1f, 1f, 1f};
    /**
     * Blocks the game does not draw either.
     */
    /**
     * Plants Minecraft always draws in the middle of their block.
     */
    private static final Set<String> CENTRED = Set.of("cactus_flower", "sea_pickle");
    private static final Set<String> INVISIBLE = Set.of("air", "cave_air", "void_air", "barrier", "light",
            "structure_void", "moving_piston");
    private static final float[] ZERO_NORMAL = {0f, 0f, 0f};
    private static final float[][] CUBE_NORMALS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final float[][][] CUBE_FACES = {
            {{1, 0, 1}, {1, 0, 0}, {1, 1, 0}, {1, 1, 1}},
            {{0, 0, 0}, {0, 0, 1}, {0, 1, 1}, {0, 1, 0}},
            {{0, 1, 1}, {1, 1, 1}, {1, 1, 0}, {0, 1, 0}},
            {{0, 0, 0}, {1, 0, 0}, {1, 0, 1}, {0, 0, 1}},
            {{0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}},
            {{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}},
    };
    private static final ModelQuad.Direction3[] SIDES = {ModelQuad.Direction3.WEST, ModelQuad.Direction3.EAST,
            ModelQuad.Direction3.DOWN, ModelQuad.Direction3.UP, ModelQuad.Direction3.NORTH, ModelQuad.Direction3.SOUTH};
    private static final float[] NO_OFFSET = {0, 0};
    /** Degrees about x, y and z that Conquest Reforged turns its leaves by, a different set from block to block. */
    private static final int[][] LEAF_TURNS = {{0, 0, 5}, {40, -40, 10}, {-35, -15, 160}, {-115, 40, -70}, {20, 65, -10}, {-135, 40, -45}};
    private static final float[][] CUBE_UVS = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
    private final BlockModels models;
    private final TextureAtlas atlas;
    private final TintColors plains;
    private volatile TintColors tints;
    private volatile boolean plantOffsets = true;

    /**
     * @param models Block models from the assets.
     * @param atlas  Packed block textures.
     * @param tints  Colors for grass, foliage and dry plants, which Minecraft tints by biome.
     */
    public TexturedMesher(BlockModels models, TextureAtlas atlas, TintColors tints) {
        this.models = models;
        this.atlas = atlas;
        this.plains = tints;
        this.tints = tints;
    }

    /**
     * Hides faces between full blocks only, so hiding one class never reveals holes in another.
     *
     * @param grid The tree's shapes.
     * @param side Side the face looks toward.
     */
    private static boolean hidden(ShapeGrid grid, int x, int y, int z, ModelQuad.Direction3 side) {
        int dx = 0;
        int dy = 0;
        int dz = 0;
        switch (side) {
            case DOWN -> dy = -1;
            case UP -> dy = 1;
            case NORTH -> dz = -1;
            case SOUTH -> dz = 1;
            case WEST -> dx = -1;
            case EAST -> dx = 1;
        }
        return isCube(grid.get(x + dx, y + dy, z + dz));
    }

    /**
     * Minecraft's random sideways shift of a plant, so grass and flowers do not stand in rows. It depends only on the
     * block's column, so both halves of a tall plant move together. Within a quarter block either way.
     *
     * @return The shift along x and z, in blocks.
     */
    static float[] plantOffset(int x, int z) {
        long first = (long) (x * 0x2FC20F) ^ (long) z * 0x6EBFFF5L;
        long second = 0x285B825L * first * first + 0x0BL * first;
        return new float[]{((second >> 16 & 0xF) / 15f - 0.5f) * 0.5f, ((second >> 24 & 0xF) / 15f - 0.5f) * 0.5f};
    }

    /**
     * A log, wood or a decoration such as moss that fills its block.
     *
     * @param shape Shape to check.
     */
    private static boolean isCube(Shape shape) {
        return shape != null && shape.shapeClass() == ShapeClass.FULL;
    }

    /**
     * Only whole cubes cast and receive ambient occlusion, as in Minecraft.
     *
     * @param shape Shape to check.
     */
    private static boolean occludes(Shape shape) {
        return isCube(shape) || shape instanceof Shape.Leaves;
    }

    /**
     * Whether a neighbor darkens a corner: it must occlude and be shown, so hidden leaves leave no shadow behind.
     *
     * @param neighbor  The block beside the corner, or null.
     * @param occluders The shape classes shown that may darken.
     */
    private static boolean darkens(Shape neighbor, Set<ShapeClass> occluders) {
        return neighbor != null && occludes(neighbor) && occluders.contains(neighbor.shapeClass());
    }

    /**
     * Light from 0 to 1 at each quad corner, from the four blocks in front of the face that touch that corner.
     *
     * @param grid      The tree's shapes.
     * @param quad      The face.
     * @param occluders The shape classes shown that may darken.
     */
    private static float[] cornerLight(ShapeGrid grid, int x, int y, int z, ModelQuad quad, Set<ShapeClass> occluders) {
        float[] normal = quad.normal();
        int axis = 0;
        for (int i = 1; i < 3; i++) {
            if (Math.abs(normal[i]) > Math.abs(normal[axis])) {
                axis = i;
            }
        }
        int[] front = {x, y, z};
        front[axis] += normal[axis] > 0 ? 1 : -1;
        int first = (axis + 1) % 3;
        int second = (axis + 2) % 3;
        float[] light = new float[4];
        for (int corner = 0; corner < 4; corner++) {
            int firstStep = quad.positions()[corner * 3 + first] >= 0.5f ? 1 : -1;
            int secondStep = quad.positions()[corner * 3 + second] >= 0.5f ? 1 : -1;
            int blocked = 0;
            for (int a = 0; a <= 1; a++) {
                for (int b = 0; b <= 1; b++) {
                    int[] cell = front.clone();
                    cell[first] += a * firstStep;
                    cell[second] += b * secondStep;
                    Shape neighbor = grid.get(cell[0], cell[1], cell[2]);
                    if (darkens(neighbor, occluders)) {
                        blocked++;
                    }
                }
            }
            light[corner] = 1 - blocked * OCCLUSION_STEP;
        }
        return light;
    }

    /**
     * A Conquest Reforged piece's faces, drawn from its hard-coded shape in its wood's bark.
     */
    private static List<ModelQuad> quads(Shape.Piece piece) {
        return piece.piece().faces().stream().map(face -> new ModelQuad(face.corners(), face.uvs(), face.normal(),
                TextureAtlas.CONQUEST + (face.twig() == 0 ? piece.wood().name() : piece.wood().twigs() + face.twig()),
                -1, side(face), true)).toList();
    }

    /**
     * Conquest Reforged's leaves in a simplified shape of about the mod's size.
     */
    private static List<ModelQuad> quads(Shape.Foliage foliage, int turn) {
        ConquestLeaves leaves = foliage.leaves();
        List<String> pictures = leaves.extraPictures();
        return switch (foliage.part()) {
            case INSIDE -> bushy(leaves.upright(), leaves.tilted(), leaves.tinted(), turn);
            case TOP -> top(pictures.get(1), pictures.get(2), leaves.rim() == ConquestLeaves.Rim.BOUGH ? 9.5 : 1);
            case RIM -> switch (leaves.rim()) {
                case LEAVES, TUFTS -> bushy(pictures.get(0), pictures.get(0), false, turn);
                case BOUGH -> bough(pictures.get(0), foliage.heading());
                case TWIGS -> twigs(pictures, foliage.heading());
            };
        };
    }

    /**
     * The top of a crown: crossed upright planes, two blocks wide and high, with the tip's above them.
     *
     * @param tipHeight Where the tip's planes start, in pixels.
     */
    private static List<ModelQuad> top(String low, String tip, double tipHeight) {
        List<ModelQuad> quads = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double y = i < 2 ? -3.5 : tipHeight;
            quads.add(plane(i < 2 ? low : tip, -1, i < 2 ? 45 + i * 90 : i * 90 + 17, 0, 1, 1, 0,
                    -16, y, 0, 16, y, 0, 16, y + 32, 0, -16, y + 32, 0));
        }
        return quads;
    }

    /**
     * A drooping bough: needles hang to both sides of a spine that dips and rises again, over a flat spray.
     */
    private static List<ModelQuad> bough(String picture, int heading) {
        int kind = heading / ConquestLeaves.HEADINGS;
        int side0 = heading % ConquestLeaves.HEADINGS / 3 * 90;
        if (kind >= 2) {
            return spray(picture, side0, kind == 2 ? 1 : -1);
        }
        List<ModelQuad> quads = new ArrayList<>();
        double yaw = side0 + new int[]{0, 20, -20}[heading % 3];
        double up = kind * 8;
        double[][] spine = {{12 + up, 18}, {2 + up, 4}, {up, -8}, {6 + up, -21}};
        for (int i = 0; i < 3; i++) {
            double[] from = spine[i];
            double[] to = spine[i + 1];
            double u = i % 2 * 0.28;
            for (int side = -1; side <= 1; side += 2) {
                quads.add(plane(picture, -1, yaw, u, 0.375, u + 0.28, 0.0625, side * 8, from[0] - 7, from[1], side * 8, to[0] - 7, to[1],
                        0, to[0] + 1, to[1], 0, from[0] + 1, from[1]));
            }
            quads.add(plane(picture, -1, yaw, i * 0.23, 0.0625, i * 0.23 + 0.23, 0, 0, from[0], from[1], 0, to[0], to[1],
                    0, to[0] + 3, to[1], 0, from[0] + 3, from[1]));
        }
        quads.add(plane(picture, -1, yaw, 0.1, 1, 1, 0.375, -10, 2 + up, 8, 10, 2 + up, 8, 10, up - 3, -13, -10, up - 3, -13));
        return quads;
    }

    /**
     * A tall spray: three twigs at different heights fan out, with needles hanging to both sides of each.
     *
     * @param turn 1 or -1 for which side the highest twig is on.
     */
    private static List<ModelQuad> spray(String picture, double yaw, int turn) {
        List<ModelQuad> quads = new ArrayList<>();
        double[][] twigs = {{0, 8, 12}, {35, 12, 19}, {-35, 5, 9}};
        for (double[] twig : twigs) {
            for (int half = 0; half < 2; half++) {
                double from = 9 - half * 13;
                double to = from - 13;
                double low = half == 0 ? twig[1] : (twig[1] + twig[2]) / 2;
                double high = half == 0 ? (twig[1] + twig[2]) / 2 : twig[2];
                double u = half * 0.28;
                for (int side = -1; side <= 1; side += 2) {
                    quads.add(plane(picture, -1, yaw + turn * twig[0], u, 0.375, u + 0.28, 0.0625, side * 5, low - 8, from,
                            side * 5, high - 8, to, 0, high + 1, to, 0, low + 1, from));
                }
            }
        }
        return quads;
    }

    /**
     * Three thin twigs that fan out and hang.
     *
     * @param pictures The bare twig and the leaves on it.
     */
    private static List<ModelQuad> twigs(List<String> pictures, int heading) {
        List<ModelQuad> quads = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            // From the twig's foot, up in the picture's lower left corner, to its tip in the upper right one.
            double lean = (i / 2 - 1) * 9;
            quads.add(plane(pictures.get(i % 2), i % 2 - 1, heading / 3 * 90 + (i / 2 - 1) * 40, 0, 1, 1, 0,
                    0, 9, 8, lean, -13, -1, 0, -9, -21, -lean, 13, -12));
        }
        return quads;
    }

    /**
     * One plane of leaves.
     *
     * @param tint    0 when the biome colors it, or -1.
     * @param yaw     Degrees to turn it clockwise around the middle of the block.
     * @param u0      Left of the picture's part; then its bottom, right and top.
     * @param corners Four corners in pixels from the block's floor and middle: lower left, lower right, upper right, upper left.
     */
    private static ModelQuad plane(String picture, int tint, double yaw, double u0, double v0, double u1, double v1, double... corners) {
        double cos = Math.cos(Math.toRadians(yaw));
        double sin = Math.sin(Math.toRadians(yaw));
        float[] at = new float[12];
        for (int i = 0; i < 12; i += 3) {
            at[i] = (float) (0.5 + (corners[i] * cos - corners[i + 2] * sin) / 16);
            at[i + 1] = (float) (corners[i + 1] / 16);
            at[i + 2] = (float) (0.5 + (corners[i] * sin + corners[i + 2] * cos) / 16);
        }
        return new ModelQuad(at, new float[]{(float) u0, (float) v0, (float) u1, (float) v0, (float) u1, (float) v1, (float) u0, (float) v1},
                ZERO_NORMAL, TextureAtlas.conquest(picture), tint, null, false);
    }

    /**
     * Bushy leaves: six planes, two blocks wide, that cross in the middle of the block.
     *
     * @param turn Which of the mod's ways to turn them.
     */
    private static List<ModelQuad> bushy(String upright, String tilted, boolean tinted, int turn) {
        List<ModelQuad> quads = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            for (int side = -1; side <= 1; side += 2) {
                float[] corners = new float[12];
                for (int corner = 0; corner < 4; corner++) {
                    double along = corner == 0 || corner == 3 ? -1 : 1;
                    double across = (corner < 2 ? -1 : 1) * Math.sqrt(0.5);
                    // The upright planes stand on their edge; the others lie across the two level axes.
                    double[] at = new double[3];
                    at[axis] = axis == 1 ? corner < 2 ? -1 : 1 : along;
                    at[(axis + 1) % 3] = axis == 1 ? along * Math.sqrt(0.5) : across;
                    at[(axis + 2) % 3] = side * (axis == 1 ? along * Math.sqrt(0.5) : across);
                    for (int i = 0; i < 3; i++) {
                        double angle = Math.toRadians(LEAF_TURNS[turn][i]);
                        double a = at[(i + 1) % 3];
                        double b = at[(i + 2) % 3];
                        at[(i + 1) % 3] = a * Math.cos(angle) - b * Math.sin(angle);
                        at[(i + 2) % 3] = a * Math.sin(angle) + b * Math.cos(angle);
                    }
                    for (int i = 0; i < 3; i++) {
                        corners[corner * 3 + i] = (float) (0.5 + at[i]);
                    }
                }
                quads.add(new ModelQuad(corners, new float[]{0, 1, 1, 1, 1, 0, 0, 0}, ZERO_NORMAL,
                        TextureAtlas.conquest(axis == 1 ? upright : tilted), tinted ? 0 : -1, null, false));
            }
        }
        return quads;
    }

    private static ModelQuad.@Nullable Direction3 side(ConquestPiece.Face face) {
        float[] n = face.normal();
        float[] c = face.corners();
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(n[axis]) > 0.999f && c[axis] == (n[axis] > 0 ? 1 : 0)) {
                return SIDES[axis * 2 + (n[axis] > 0 ? 1 : 0)];
            }
        }
        return null;
    }

    /**
     * The block name without namespace or properties.
     *
     * @param state Block state.
     */
    private static String bareName(String state) {
        int bracket = state.indexOf('[');
        String name = bracket < 0 ? state : state.substring(0, bracket);
        return name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
    }

    /**
     * The tints of plains, which a design with no biome shows.
     */
    public TintColors plains() {
        return plains;
    }

    /**
     * Tints grass and foliage as a biome does from now on, or as plains does for none.
     *
     * @param biome Biome name, or null.
     */
    public void setBiome(String biome) {
        tints = plains.forBiome(biome);
    }

    /**
     * Turns Minecraft's random sideways shift of plants on or off for the meshes built from now on.
     *
     * @param on Whether plants are shifted.
     */
    public void setPlantOffsets(boolean on) {
        plantOffsets = on;
    }

    /**
     * Builds textured triangles from each block's real Minecraft model, one list per shape class. Hidden faces between
     * cubes are skipped, corners are darkened by nearby blocks, and blocks with no model are drawn magenta and reported.
     *
     * @param grid   The tree's shapes.
     * @param blocks The tree's chosen blocks.
     */
    public Result mesh(ShapeGrid grid, TreeBlocks blocks) {
        return mesh(grid, blocks, OCCLUDERS);
    }

    /**
     * As {@link #mesh(ShapeGrid, TreeBlocks)}, with corners darkened only by the shape classes that are shown, so
     * hiding leaves also takes away their shadow on the wood.
     *
     * @param grid      The tree's shapes.
     * @param blocks    The tree's chosen blocks.
     * @param occluders The shape classes shown that may darken; others are treated as empty.
     */
    public Result mesh(ShapeGrid grid, TreeBlocks blocks, Set<ShapeClass> occluders) {
        Set<ShapeClass> darkening = Set.copyOf(occluders.stream().filter(OCCLUDERS::contains).toList());
        Map<ShapeClass, Buffer> buffers = new EnumMap<>(ShapeClass.class);
        for (ShapeClass shapeClass : ShapeClass.values()) {
            buffers.put(shapeClass, new Buffer());
        }
        BlockResolver.Cached states = new BlockResolver.Cached(blocks);
        Map<String, List<ModelQuad>> quadCache = new HashMap<>();
        Set<String> unknown = new TreeSet<>();
        grid.forEachSorted((x, y, z, shape) -> {
            String state = states.at(shape, x, y, z);
            if (state == null && !(shape instanceof Shape.Piece || shape instanceof Shape.Foliage)) {
                return;
            }
            int turn = shape instanceof Shape.Foliage ? Math.floorMod(Objects.hash(x, y, z) * 0x9E3779B9 >>> 8, LEAF_TURNS.length) : 0;
            Function<String, List<ModelQuad>> build = key -> switch (shape) {
                case Shape.Piece piece -> quads(piece);
                case Shape.Foliage foliage -> quads(foliage, turn);
                default -> models.quads(state);
            };
            // Without a wood or leaves picked there is no state to remember the faces by.
            List<ModelQuad> quads = state == null ? build.apply("") : quadCache.computeIfAbsent(state + turn, build);
            Buffer buffer = buffers.get(shape.shapeClass());
            if (quads.isEmpty()) {
                if (INVISIBLE.contains(bareName(state))) {
                    return;
                }
                unknown.add(bareName(state));
                addMagentaCube(buffer, x, y, z);
                return;
            }
            String name = state == null ? "" : bareName(state);
            boolean cube = isCube(shape);
            boolean occluded = occludes(shape);
            float[] offset = plantOffsets && shape instanceof Shape.Plant plant && plant.half() != PlantHalf.FULL
                    && !CENTRED.contains(name)
                    ? plantOffset(x, z)
                    : NO_OFFSET;
            for (ModelQuad quad : quads) {
                if (cube && quad.cull() != null && hidden(grid, x, y, z, quad.cull())) {
                    continue;
                }
                addQuad(buffer, x, y, z, offset[0], offset[1], quad, name,
                        occluded ? cornerLight(grid, x, y, z, quad, darkening) : NO_OCCLUSION);
            }
        });
        Map<ShapeClass, float[]> meshes = new EnumMap<>(ShapeClass.class);
        buffers.forEach((shapeClass, buffer) -> meshes.put(shapeClass, buffer.toArray()));
        return new Result(meshes, Set.copyOf(unknown), darkening);
    }

    /**
     * Adds one model face as two triangles, tinted where the model asks and shaded per corner.
     *
     * @param out       Receives the triangles.
     * @param quad      The face.
     * @param blockName Block name, used for its tint.
     * @param light     Light at each corner.
     */
    /**
     * Textured block faces for a forest scene's ground: each face takes the grass block's or dirt's own quads on that
     * side, so the grass top is tinted and its sides carry the tinted overlay.
     *
     * @param faces The visible faces, as from {@link TerrainBlocks#faces}.
     * @return Vertex data, {@link #FLOATS_PER_VERTEX} floats per vertex.
     */
    public float[] terrain(List<TerrainBlocks.Face> faces) {
        Buffer buffer = new Buffer();
        List<ModelQuad> grass = models.quads("minecraft:grass_block[snowy=false]");
        List<ModelQuad> dirt = models.quads("minecraft:dirt");
        for (TerrainBlocks.Face face : faces) {
            for (ModelQuad quad : face.grass() ? grass : dirt) {
                if (quad.cull() == face.side()) {
                    addQuad(buffer, face.x(), face.y(), face.z(), quad, face.grass() ? "grass_block" : "dirt", NO_OCCLUSION);
                }
            }
        }
        return buffer.toArray();
    }

    private void addQuad(Buffer out, int x, int y, int z, ModelQuad quad, String blockName, float[] light) {
        addQuad(out, x, y, z, 0, 0, quad, blockName, light);
    }

    private void addQuad(Buffer out, int x, int y, int z, float offsetX, float offsetZ, ModelQuad quad,
                         String blockName, float[] light) {
        float[] bounds = atlas.uvBounds(quad.texture());
        float[] tint = tints.color(blockName, quad.tintIndex());
        float[] normal = quad.shade() ? quad.normal() : ZERO_NORMAL;
        // Splitting along the brighter diagonal keeps a dark corner from smearing across the whole face.
        int[] triangles = light[0] + light[2] < light[1] + light[3] ? FLIPPED_TRIANGLES : QUAD_TRIANGLES;
        for (int corner : triangles) {
            float u = bounds[0] + quad.uvs()[corner * 2] * (bounds[2] - bounds[0]);
            float v = bounds[1] + quad.uvs()[corner * 2 + 1] * (bounds[3] - bounds[1]);
            float[] lit = {tint[0] * light[corner], tint[1] * light[corner], tint[2] * light[corner]};
            out.vertex(x + offsetX + quad.positions()[corner * 3], y + quad.positions()[corner * 3 + 1],
                    z + offsetZ + quad.positions()[corner * 3 + 2], normal, u, v, lit);
        }
    }

    /**
     * A full magenta cube, which marks a block the assets have no model for.
     *
     * @param out Receives the triangles.
     */
    private void addMagentaCube(Buffer out, int x, int y, int z) {
        float[] bounds = atlas.uvBounds(null);
        for (int face = 0; face < CUBE_FACES.length; face++) {
            for (int corner : QUAD_TRIANGLES) {
                float[] position = CUBE_FACES[face][corner];
                float[] uv = CUBE_UVS[corner];
                out.vertex(x + position[0], y + position[1], z + position[2], CUBE_NORMALS[face],
                        bounds[0] + uv[0] * (bounds[2] - bounds[0]), bounds[1] + uv[1] * (bounds[3] - bounds[1]), WHITE);
            }
        }
    }

    /**
     * The meshes per shape class, and the block names that had no usable model.
     *
     * @param meshes        Vertex data for each shape class.
     * @param unknownBlocks Block names that had no usable model and were drawn magenta.
     * @param occluders     The shape classes whose blocks darkened corners, so the mesh can be rebuilt when that
     *                      changes.
     */
    public record Result(Map<ShapeClass, float[]> meshes, Set<String> unknownBlocks, Set<ShapeClass> occluders) {
    }

    /**
     * A growable list of vertices: position, normal, texture coordinates and color.
     */
    private static final class Buffer {
        private float[] data = new float[4096];
        private int size;

        /**
         * Appends one vertex.
         *
         * @param x      Position x.
         * @param y      Position y.
         * @param z      Position z.
         * @param normal Face normal.
         * @param u      Texture u.
         * @param v      Texture v.
         * @param tint   Color multiplier.
         */
        void vertex(float x, float y, float z, float[] normal, float u, float v, float[] tint) {
            if (size + FLOATS_PER_VERTEX > data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = x;
            data[size++] = y;
            data[size++] = z;
            data[size++] = normal[0];
            data[size++] = normal[1];
            data[size++] = normal[2];
            data[size++] = u;
            data[size++] = v;
            data[size++] = tint[0];
            data[size++] = tint[1];
            data[size++] = tint[2];
        }

        float[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }
}
