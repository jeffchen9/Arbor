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

package com.jeffch.arbor.scene;

import java.awt.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * Sets how often each design proposes a tree so the forest comes out with the density and the mix asked for on the
 * ground that is really painted. Space and shade decide much of what gets planted, so asking for trees in proportion to
 * their shares gives the mix the ground allows, not the one asked for.
 *
 * <p>The world is cut into fixed blocks. Each block with paint is planted again and again, nudging the boost of every
 * design toward its target count, and the boosts at any place blend those of the blocks around it. A block's boosts
 * depend only on its own seed, designs and paint, never on the area being exported, so areas planned apart agree.
 */
public final class ForestCalibration implements ForestPlanner.Boost {
    static final int BLOCK = 128;
    private static final int PASSES = 5;
    private static final double GOOD_ENOUGH = 0.08;
    /**
     * Blocks with less paint than this share of the ground count for nothing and take their neighbours' boosts.
     */
    private static final double MIN_PAINT = 0.02;
    /**
     * Paint is read this far past a block, as far as a tree outside it can matter to the trees inside.
     */
    private static final int MARGIN = 48;
    private static final int STRIDE = 2;
    private static final Map<List<Object>, Block> CACHE = new ConcurrentHashMap<>();
    private final Map<Long, Block> blocks = new HashMap<>();
    private final int count;

    /**
     * @param density Trees wanted per 1000 blocks of ground painted fully.
     */
    ForestCalibration(long seed, List<ForestPlanner.Species> species, ForestPlanner.Paint paint, double shade,
                      double density, Rectangle window) {
        count = species.size();
        int x0 = Math.floorDiv(window.x - BLOCK / 2, BLOCK);
        int x1 = Math.floorDiv(window.x + window.width + BLOCK / 2, BLOCK);
        int z0 = Math.floorDiv(window.y - BLOCK / 2, BLOCK);
        int z1 = Math.floorDiv(window.y + window.height + BLOCK / 2, BLOCK);
        int width = x1 - x0 + 1;
        Block[] made = new Block[width * (z1 - z0 + 1)];
        IntStream.range(0, made.length).parallel().forEach(i ->
                made[i] = block(seed, species, paint, shade, density, x0 + i % width, z0 + i / width));
        for (int i = 0; i < made.length; i++) {
            blocks.put(key(x0 + i % width, z0 + i / width), made[i]);
        }
    }

    private static long key(int bx, int bz) {
        return (long) bx << 32 | bz & 0xFFFFFFFFL;
    }

    private static Block block(long seed, List<ForestPlanner.Species> species, ForestPlanner.Paint paint, double shade,
                               double density, int bx, int bz) {
        Rectangle area = new Rectangle(bx * BLOCK, bz * BLOCK, BLOCK, BLOCK);
        int[] sum = {0};
        int[] seen = {0};
        long[] hash = {1};
        for (int z = area.y - MARGIN; z < area.y + BLOCK + MARGIN; z += STRIDE) {
            for (int x = area.x - MARGIN; x < area.x + BLOCK + MARGIN; x += STRIDE) {
                int value = paint.at(x, z);
                hash[0] = hash[0] * 31 + value;
                if (area.contains(x, z)) {
                    sum[0] += value;
                    seen[0]++;
                }
            }
        }
        double painted = sum[0] / (15.0 * seen[0]);
        return CACHE.computeIfAbsent(List.of(seed, species, shade, density, bx, bz, hash[0]),
                key -> painted < MIN_PAINT ? new Block(new double[species.size()], 0)
                        : new Block(calibrate(seed, species, paint, shade, density, area, painted), painted));
    }

    /**
     * Plants a block with the same boost for every spot in it and corrects each design's boost by how far its count
     * is from its target, until they are near.
     */
    private static double[] calibrate(long seed, List<ForestPlanner.Species> species, ForestPlanner.Paint paint,
                                      double shade, double density, Rectangle area, double painted) {
        int n = species.size();
        int total = species.stream().mapToInt(ForestPlanner.Species::share).sum();
        int top = species.stream().mapToInt(ForestPlanner.Species::share).max().orElse(1);
        double wanted = density / 1000 * area.width * area.height * painted;
        double[] target = new double[n];
        double[] boost = new double[n];
        double[] limit = new double[n];
        for (int i = 0; i < n; i++) {
            ForestPlanner.Species one = species.get(i);
            target[i] = total > 0 ? wanted * one.share() / total : 0;
            limit[i] = one.share() > 0 ? (double) top / one.share() : 1;
            double cell = Math.max(1, one.spacing() * 2 / 3);
            double cells = area.width * area.height / (cell * cell) * painted;
            boost[i] = Math.min(limit[i], 1.5 * target[i] / Math.max(1, cells) * limit[i]);
        }
        double[] best = boost.clone();
        double bestError = Double.MAX_VALUE;
        for (int pass = 0; pass < PASSES; pass++) {
            double[] now = boost.clone();
            int[] counts = new int[n];
            ForestPlanner.plan(seed, area, species, paint, shade, (s, x, z) -> now[s])
                    .forEach(spot -> counts[spot.species()]++);
            double error = 0;
            for (int i = 0; i < n; i++) {
                if (target[i] >= 3) {
                    error = Math.max(error, Math.abs(counts[i] - target[i]) / target[i]);
                }
                if (target[i] > 0) {
                    boost[i] = Math.clamp(boost[i] * Math.clamp(Math.pow(target[i] / Math.max(counts[i], 0.5), 0.8),
                            0.25, 4), 1e-4, limit[i]);
                }
            }
            if (error < bestError) {
                bestError = error;
                best = now;
            }
            if (error < GOOD_ENOUGH) {
                break;
            }
        }
        return best;
    }

    @Override
    public double at(int species, int x, int z) {
        double fx = (x + 0.5) / BLOCK - 0.5;
        double fz = (z + 0.5) / BLOCK - 0.5;
        int bx = (int) Math.floor(fx);
        int bz = (int) Math.floor(fz);
        double tx = fx - bx;
        double tz = fz - bz;
        double total = 0;
        double sum = 0;
        for (int dz = 0; dz <= 1; dz++) {
            for (int dx = 0; dx <= 1; dx++) {
                Block block = blocks.get(key(bx + dx, bz + dz));
                double weight = (dx == 0 ? 1 - tx : tx) * (dz == 0 ? 1 - tz : tz);
                if (block != null && block.weight() > 0) {
                    weight *= block.weight();
                    total += weight;
                    sum += weight * block.boost()[species];
                }
            }
        }
        return total > 0 ? sum / total : 1;
    }

    /**
     * The boosts of one block and how much it counts.
     */
    private record Block(double[] boost, double weight) {
    }
}
