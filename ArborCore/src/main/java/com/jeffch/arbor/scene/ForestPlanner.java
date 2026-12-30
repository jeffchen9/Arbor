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
import java.util.*;
import java.util.List;

/**
 * Decides where trees stand in an endless painted world. Every choice comes from the seed and block coordinates, so any
 * two areas planned apart agree where they meet.
 *
 * <p>Each design lays a grid over the world and proposes one tree in each cell, as often as its share asks. A tree is
 * planted unless a stronger one near it, itself planted, stands too close or leaves it too dark. Taller designs are
 * stronger, so small trees fill in beneath them. Deciding a tree first decides the stronger trees it depends on,
 * however far that chain leads, so the answer is the one planning the whole world at once would give.
 */
public final class ForestPlanner {
    /**
     * A tree this much shorter than its neighbour, or more, stands under it.
     */
    static final double UNDERSTORY = 0.6;
    /**
     * The share of light a whole crown overhead takes away at full shade.
     */
    static final double OPACITY = 0.5;
    /**
     * No tree is planted with less estimated light than this.
     */
    static final double MIN_LIGHT = 0.1;

    private ForestPlanner() {
    }

    /**
     * The trees standing in an area, strongest first. The order of two trees is the same whatever area they were
     * planned in.
     *
     * @param seed  World seed, mixed with something telling layers apart.
     * @param area  Columns to plan; x and width are x, y and height are z.
     * @param shade How strongly crowns overhead keep trees from growing beneath them, from 0 to 1.
     */
    public static List<Spot> plan(long seed, Rectangle area, List<Species> species, Paint paint, double shade) {
        return plan(seed, area, species, paint, shade, Boost.NONE);
    }

    /**
     * As above, with each design's chance of proposing a tree scaled by a boost.
     */
    public static List<Spot> plan(long seed, Rectangle area, List<Species> species, Paint paint, double shade,
                                  Boost boost) {
        if (species.stream().mapToInt(Species::share).sum() <= 0 || area.isEmpty()) {
            return List.of();
        }
        Grid grid = new Grid(seed, species, paint, shade, boost);
        List<Proposal> planted = new ArrayList<>();
        for (int s = 0; s < species.size(); s++) {
            int cell = grid.cell[s];
            for (int j = Math.floorDiv(area.y, cell); j <= Math.floorDiv(area.y + area.height - 1, cell); j++) {
                for (int i = Math.floorDiv(area.x, cell); i <= Math.floorDiv(area.x + area.width - 1, cell); i++) {
                    Proposal proposal = grid.at(s, i, j);
                    if (proposal != null && area.contains(proposal.x, proposal.z) && grid.planted(proposal)) {
                        planted.add(proposal);
                    }
                }
            }
        }
        planted.sort(ForestPlanner::strongerFirst);
        return planted.stream().map(p -> new Spot(p.x, p.z, p.species, mix(~seed, p.x, p.z))).toList();
    }

    private static int strongerFirst(Proposal a, Proposal b) {
        int order = Double.compare(b.height, a.height);
        if (order == 0) {
            order = Long.compare(b.priority, a.priority);
        }
        if (order == 0) {
            order = Integer.compare(a.x, b.x);
        }
        return order != 0 ? order : Integer.compare(a.z, b.z);
    }

    private static long mix(long seed, int x, int z) {
        long h = seed;
        h = (h ^ x) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 29) ^ z) * 0x94D049BB133111EBL;
        return h ^ (h >>> 32);
    }

    private enum State {WAITING, PLANTED, DROPPED}

    /**
     * How much more or less often a design proposes a tree at a place than its share alone says, as a multiplier; see
     * {@link ForestCalibration}.
     */
    @FunctionalInterface
    public interface Boost {
        Boost NONE = (species, x, z) -> 1;

        double at(int species, int x, int z);
    }

    /**
     * How strongly a column is painted, from 0 (no trees) to 15 (as dense as spacing allows).
     */
    @FunctionalInterface
    public interface Paint {
        int at(int x, int z);
    }

    /**
     * What the planner knows about one design: how often it is picked, the room it wants, and its estimated size.
     */
    public record Species(int share, int spacing, double height, double crownRadius) {
    }

    /**
     * One planted tree. {@code species} indexes the list given to {@link #plan}.
     */
    public record Spot(int x, int z, int species, long seed) {
    }

    /**
     * The proposals of every design's grid, made and decided as they are first asked about.
     */
    private static final class Grid {
        final int[] cell;
        private final long seed;
        private final List<Species> species;
        private final int maxShare;
        private final Paint paint;
        private final double shade;
        private final Boost boost;
        private final List<Map<Long, Proposal>> proposals = new ArrayList<>();

        Grid(long seed, List<Species> species, Paint paint, double shade, Boost boost) {
            this.boost = boost;
            this.seed = seed;
            this.species = species;
            this.maxShare = species.stream().mapToInt(Species::share).max().orElse(1);
            this.paint = paint;
            this.shade = shade;
            cell = new int[species.size()];
            for (int s = 0; s < cell.length; s++) {
                cell[s] = Math.max(1, species.get(s).spacing() * 2 / 3);
                proposals.add(new HashMap<>());
            }
        }

        /**
         * A design's proposal in one of its cells, or null where the paint or its share leaves the cell empty.
         */
        Proposal at(int s, int i, int j) {
            // Multiplied so that neighbouring cells do not share a slot of the map.
            long key = ((long) i << 32 | j & 0xFFFFFFFFL) * 0x9E3779B97F4A7C15L;
            Map<Long, Proposal> known = proposals.get(s);
            Proposal proposal = known.get(key);
            if (proposal != null || known.containsKey(key)) {
                return proposal;
            }
            Species one = species.get(s);
            Random random = new Random(mix(seed ^ (s + 1) * 0x9E3779B97F4A7C15L, i, j));
            int x = i * cell[s] + random.nextInt(cell[s]);
            int z = j * cell[s] + random.nextInt(cell[s]);
            int strength = paint.at(x, z);
            if (one.share() > 0 && strength > 0 && random.nextInt(15) < strength
                    && random.nextDouble() * maxShare < one.share() * boost.at(s, x, z)) {
                proposal = new Proposal(x, z, s, one.height(), random.nextLong());
            }
            known.put(key, proposal);
            return proposal;
        }

        boolean planted(Proposal wanted) {
            // A stack of its own rather than recursion, so a long chain of dependencies cannot overflow. Each proposal
            // only ever waits on stronger ones, so the chain ends.
            Deque<Proposal> open = new ArrayDeque<>();
            open.push(wanted);
            while (!open.isEmpty()) {
                Proposal own = open.peek();
                if (own.state == State.WAITING) {
                    Proposal blocker = settle(own);
                    if (blocker != null) {
                        open.push(blocker);
                        continue;
                    }
                }
                open.pop();
            }
            return wanted.state == State.PLANTED;
        }

        /**
         * Plants or drops a proposal, or returns a stronger one that has to be decided first.
         */
        private Proposal settle(Proposal own) {
            Species self = species.get(own.species);
            double light = 1;
            Proposal undecided = null;
            for (int t = 0; t < species.size(); t++) {
                Species that = species.get(t);
                if (that.share() <= 0) {
                    continue;
                }
                boolean beneath = self.height() < UNDERSTORY * that.height();
                int room = beneath ? self.spacing() : Math.max(self.spacing(), that.spacing());
                boolean shades = beneath && shade > 0;
                double radius = shades ? Math.max(room, that.crownRadius() + self.crownRadius()) : room;
                int size = cell[t];
                for (int j = Math.floorDiv((int) Math.floor(own.z - radius), size); j <= Math.floorDiv((int) Math.ceil(own.z + radius), size); j++) {
                    for (int i = Math.floorDiv((int) Math.floor(own.x - radius), size); i <= Math.floorDiv((int) Math.ceil(own.x + radius), size); i++) {
                        Proposal other = at(t, i, j);
                        if (other == null || other == own || other.state == State.DROPPED || strongerFirst(other, own) > 0) {
                            continue;
                        }
                        double distance = Math.hypot(own.x - other.x, own.z - other.z);
                        double covered = shades ? Math.clamp(
                                (that.crownRadius() + self.crownRadius() - distance) / (2 * self.crownRadius()), 0, 1) : 0;
                        if (distance >= room && covered == 0) {
                            continue;
                        }
                        if (other.state == State.WAITING) {
                            undecided = other;
                        } else if (distance < room) {
                            own.state = State.DROPPED;
                            return null;
                        } else {
                            light *= 1 - shade * OPACITY * covered;
                        }
                    }
                }
            }
            // Light only falls as more neighbours are decided, so too dark is final even while others wait.
            if (light < MIN_LIGHT) {
                own.state = State.DROPPED;
                return null;
            }
            if (undecided == null) {
                own.state = State.PLANTED;
            }
            return undecided;
        }
    }

    private static final class Proposal {
        final int x;
        final int z;
        final int species;
        final double height;
        final long priority;
        State state = State.WAITING;

        Proposal(int x, int z, int species, double height, long priority) {
            this.x = x;
            this.z = z;
            this.species = species;
            this.height = height;
            this.priority = priority;
        }
    }
}
