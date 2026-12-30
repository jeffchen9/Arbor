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

import com.jeffch.arbor.shape.ConquestLeaves;
import com.jeffch.arbor.shape.ConquestWood;
import com.jeffch.arbor.viewer.render.PngFile;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Packs every block texture into one square RGBA atlas of 32x32 tiles. Tile 0 is magenta and stands in for
 * unknown or unreadable textures. Row 0 is the top of the atlas and v=0 is the top.
 */
public final class TextureAtlas {
    /**
     * Mipmap levels below the full atlas; a 32 pixel tile reaches one pixel at level 5.
     */
    public static final int MIP_LEVELS = 5;
    static final int TILE = 32;
    /**
     * Starts the names of Conquest Reforged's textures, followed by the wood, twigs or leaves.
     */
    public static final String CONQUEST = "conquest_wood_";
    private static final int PLAIN_WOOD = 1;
    private static final int PLAIN_LEAVES = 2;
    private static final int FIRST_NAMED = 3;
    private final int cols;
    private final int size;
    private final ByteBuffer pixels;
    private byte @Nullable [][] mipmaps;
    private final Map<String, Integer> tiles = new HashMap<>();

    /**
     * Packs the tiles into one square image, after a magenta "missing" tile and plain wood and leaves.
     *
     * @param names    Texture ids, in tile order.
     * @param tileData One 32x32 RGBA tile per name.
     */
    private TextureAtlas(List<String> names, List<ByteBuffer> tileData) {
        int count = names.size() + FIRST_NAMED;
        cols = (int) Math.ceil(Math.sqrt(count));
        size = cols * TILE;
        pixels = MemoryUtil.memCalloc(size * size * 4);
        byte[] magenta = {(byte) 255, 0, (byte) 255, (byte) 255};
        byte[] wood = {(byte) 150, (byte) 138, (byte) 122, (byte) 255};
        byte[] leaf = {110, 126, 100, (byte) 255};
        for (int i = 0; i < TILE * TILE; i++) {
            blit(0, i % TILE, i / TILE, magenta);
            blit(PLAIN_WOOD, i % TILE, i / TILE, wood);
            // Leaves and twigs are pictures on flat planes, so theirs has holes.
            if ((i % TILE / 4 + i / TILE / 4) % 2 == 0) {
                blit(PLAIN_LEAVES, i % TILE, i / TILE, leaf);
            }
        }
        byte[] px = new byte[4];
        for (int t = 0; t < names.size(); t++) {
            tiles.put(names.get(t), t + FIRST_NAMED);
            ByteBuffer d = tileData.get(t);
            for (int i = 0; i < TILE * TILE; i++) {
                d.get(i * 4, px);
                blit(t + FIRST_NAMED, i % TILE, i / TILE, px);
            }
        }
    }

    /**
     * Loads every block texture in a folder into one atlas; textures that cannot be read are left out.
     *
     * @param folder Folder holding the block textures.
     */
    public static TextureAtlas load(Path folder) {
        return load(folder, null);
    }

    /**
     * The same, with Conquest Reforged's bark, twigs and leaves added.
     *
     * @param folder   Folder holding the block textures.
     * @param conquest The Conquest Reforged jar, or null for none.
     */
    public static TextureAtlas load(Path folder, @Nullable Path conquest) {
        List<Path> files = new ArrayList<>();
        if (folder != null && Files.isDirectory(folder)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder, "*.png")) {
                for (Path p : ds) if (Files.isRegularFile(p)) files.add(p);
            } catch (IOException ignored) {
                // an unreadable folder just leaves the magenta tile
            }
        }
        Collections.sort(files);
        List<String> names = new ArrayList<>();
        List<ByteBuffer> data = new ArrayList<>();
        List<Optional<ByteBuffer>> tiles = files.parallelStream().map(p -> Optional.ofNullable(decodeTile(p))).toList();
        for (int i = 0; i < files.size(); i++) {
            ByteBuffer tile = tiles.get(i).orElse(null);
            if (tile == null) continue;
            String file = files.get(i).getFileName().toString();
            names.add(file.substring(0, file.length() - 4).toLowerCase(Locale.ROOT));
            data.add(tile);
        }
        if (conquest != null) {
            addConquest(conquest, names, data);
        }
        try {
            return new TextureAtlas(names, data);
        } finally {
            data.forEach(MemoryUtil::memFree);
        }
    }

    private static void addConquest(Path jar, List<String> names, List<ByteBuffer> data) {
        try (FileSystem files = FileSystems.newFileSystem(jar)) {
            Map<String, String> textures = new TreeMap<>();
            for (String name : ConquestWood.names()) {
                textures.put(name, ConquestWood.named(name).orElseThrow().texture());
            }
            for (String name : ConquestLeaves.names()) {
                ConquestLeaves leaves = ConquestLeaves.named(name).orElseThrow();
                textures.put(leaves.upright(), leaves.textures() + leaves.upright());
                textures.put(leaves.tilted(), leaves.textures() + leaves.tilted());
                leaves.extraPictures().forEach(picture ->
                        textures.put(picture, "conquest:block/9_organic/2_leaves/" + picture));
            }
            textures.forEach((name, texture) -> {
                String[] id = texture.split(":");
                Path file = files.getPath("assets", id[0], "textures", id[1] + ".png");
                // The twigs share a big sheet; one of them is enough here.
                ByteBuffer tile = name.contains("_branches") ? twigTile(file) : decodeTile(file);
                if (tile != null) {
                    names.add(conquest(name));
                    data.add(tile);
                }
            });
            for (String twig : ConquestWood.twigPictures()) {
                ByteBuffer tile = decodeTile(files.getPath("assets/conquest/textures/block/9_organic/1_wood", twig + ".png"));
                if (tile != null) {
                    names.add(CONQUEST + twig);
                    data.add(tile);
                }
            }
        } catch (IOException ignored) {
            // an unreadable jar just leaves the magenta tile
        }
    }

    /**
     * Name in the atlas of one of Conquest Reforged's pictures.
     *
     * @param picture Its name, with any folder.
     */
    public static String conquest(String picture) {
        return CONQUEST + picture.replace('/', '_');
    }

    /**
     * The twig in the top right of a sheet of twigs, which grows from the lower left of the tile to its upper right. Its
     * leaves are few and small, so a pixel of the tile takes any color found under it.
     */
    private static ByteBuffer twigTile(Path file) {
        PngFile png = PngFile.read(file);
        if (png == null || png.width() != 256 || png.height() != 256) return null;
        ByteBuffer tile = MemoryUtil.memCalloc(TILE * TILE * 4).order(ByteOrder.BIG_ENDIAN);
        for (int y = 2; y < 82; y++) {
            for (int x = 172; x < 252; x++) {
                int argb = png.argb()[y * 256 + x];
                if (argb >>> 24 > 127) tile.putInt(((y - 2) * TILE / 80 * TILE + (x - 172) * TILE / 80) * 4, argb << 8 | 255);
            }
        }
        return tile;
    }

    /**
     * Decodes a PNG to one 32x32 RGBA tile (top square frame, nearest neighbour), or null if unreadable.
     *
     * @param file PNG file.
     */
    private static ByteBuffer decodeTile(Path file) {
        PngFile png = PngFile.read(file);
        if (png == null) return null;
        int frame = Math.min(png.width(), png.height());
        ByteBuffer tile = MemoryUtil.memAlloc(TILE * TILE * 4).order(ByteOrder.BIG_ENDIAN);
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                int argb = png.argb()[(y * frame / TILE) * png.width() + x * frame / TILE];
                // shortcut: stained glass shows solid, since the shader cuts out what is under half visible; blend it if glass matters.
                if (argb >>> 24 > 0 && argb >>> 24 < 128) argb = argb & 0xFFFFFF | 128 << 24;
                tile.putInt((y * TILE + x) * 4, argb << 8 | argb >>> 24);
            }
        }
        return tile;
    }

    private static double kept(byte[] level, int width, int x0, int y0, int tile, double scale) {
        int count = 0;
        for (int y = 0; y < tile; y++) {
            for (int x = 0; x < tile; x++) {
                if ((level[((y0 + y) * width + x0 + x) * 4 + 3] & 0xFF) * scale >= 127.5) count++;
            }
        }
        return count / (double) (tile * tile);
    }

    /**
     * Writes one pixel into a tile.
     *
     * @param tile Tile index.
     * @param x    Pixel x within the tile.
     * @param y    Pixel y within the tile.
     * @param rgba Pixel color.
     */
    private void blit(int tile, int x, int y, byte[] rgba) {
        int px = (tile % cols) * TILE + x;
        int py = (tile / cols) * TILE + y;
        pixels.put((py * size + px) * 4, rgba);
    }

    /**
     * The atlas's width and height in pixels.
     */
    public int size() {
        return size;
    }

    /**
     * Direct RGBA, row 0 on top. Owned by the atlas.
     */
    public ByteBuffer pixels() {
        return pixels;
    }

    /**
     * Smaller copies of the atlas for mipmapping, level 1 first, each tile shrunk on its own: a tile's edge never mixes
     * with its neighbour, which a shrunk atlas would do. Colors are weighted by alpha so see-through texels do not
     * darken the rest. The last level has one pixel per tile.
     *
     * @return RGBA bytes of levels 1 to {@link #MIP_LEVELS}, level n being {@code size() >> n} pixels wide.
     */
    public byte[][] mipmaps() {
        if (mipmaps == null) {
            mipmaps = shrink();
        }
        return mipmaps;
    }

    private byte[][] shrink() {
        byte[][] levels = new byte[MIP_LEVELS][];
        byte[] source = new byte[size * size * 4];
        pixels.get(0, source);
        int width = size;
        for (int level = 0; level < MIP_LEVELS; level++) {
            int half = width / 2;
            byte[] next = new byte[half * half * 4];
            for (int y = 0; y < half; y++) {
                for (int x = 0; x < half; x++) {
                    int alpha = 0;
                    int[] sum = new int[3];
                    for (int i = 0; i < 4; i++) {
                        int at = ((2 * y + i / 2) * width + 2 * x + i % 2) * 4;
                        int a = source[at + 3] & 0xFF;
                        alpha += a;
                        for (int c = 0; c < 3; c++) sum[c] += (source[at + c] & 0xFF) * a;
                    }
                    int out = (y * half + x) * 4;
                    for (int c = 0; c < 3; c++)
                        next[out + c] = (byte) (alpha == 0 ? 0 : Math.round(sum[c] / (float) alpha));
                    next[out + 3] = (byte) Math.round(alpha / 4f);
                }
            }
            keepCoverage(next, half, TILE >> (level + 1));
            levels[level] = next;
            source = next;
            width = half;
        }
        return levels;
    }

    /**
     * Scales each tile's alpha in one mip level so the share of pixels the cutout test keeps (alpha of at least a half)
     * matches the full-size tile. Without it, shrinking turns leaves with holes into thin, ragged ones.
     *
     * @param level Pixels of the level, RGBA.
     * @param width Width of the level in pixels.
     * @param tile  Width of one tile in this level.
     */
    private void keepCoverage(byte[] level, int width, int tile) {
        for (int t = 0; t < cols * cols; t++) {
            int x0 = (t % cols) * tile, y0 = (t / cols) * tile;
            int wanted = 0;
            for (int i = 0; i < TILE * TILE; i++) {
                int at = (((t / cols) * TILE + i / TILE) * size + (t % cols) * TILE + i % TILE) * 4 + 3;
                if ((pixels.get(at) & 0xFF) >= 128) wanted++;
            }
            double goal = wanted / (double) (TILE * TILE);
            if (goal == 0 || goal == 1) continue;
            double low = 1, high = 8;
            for (int step = 0; step < 12; step++) {
                double scale = (low + high) / 2;
                if (kept(level, width, x0, y0, tile, scale) < goal) low = scale;
                else high = scale;
            }
            for (int y = 0; y < tile; y++) {
                for (int x = 0; x < tile; x++) {
                    int at = ((y0 + y) * width + x0 + x) * 4 + 3;
                    level[at] = (byte) Math.min(255, Math.round((level[at] & 0xFF) * high));
                }
            }
        }
    }

    /**
     * {u0, v0, u1, v1} for a texture id such as {@code block/oak_log}; magenta tile when unknown, or a plain
     * one for Conquest Reforged's, which wait for its jar or for the design to pick a wood and leaves.
     *
     * @param texture Texture id.
     */
    public float[] uvBounds(String texture) {
        int tile = 0;
        if (texture != null) {
            String key = texture.substring(Math.max(texture.lastIndexOf('/'), texture.lastIndexOf(':')) + 1)
                    .toLowerCase(Locale.ROOT);
            String wood = key.startsWith(CONQUEST) ? key.substring(CONQUEST.length()) : null;
            tile = tiles.getOrDefault(key, wood == null ? 0
                    : wood.isEmpty() || ConquestWood.named(wood).isPresent() ? PLAIN_WOOD : PLAIN_LEAVES);
        }
        float u0 = (tile % cols) * TILE / (float) size, v0 = (tile / cols) * TILE / (float) size;
        float d = TILE / (float) size;
        return new float[]{u0, v0, u0 + d, v0 + d};
    }
}
