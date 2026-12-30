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

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.ParamResolver;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.GenerationLimitException;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Turns a skeleton into Conquest Reforged's wood pieces: thick wood by the piece that fills each block most like the real
 * surface does, thin wood by a chain of pieces that each start where the last one ended.
 */
public final class ConquestVoxelizer {
    /** Points per block along each axis when measuring how much of it is wood. */
    private static final int GRID = 8;
    /** Radius from which upright wood is carved instead of chained: chained pieces are 8 pixels thick at most. */
    private static final double CARVED_UPRIGHT = 0.25;
    /** The same for level wood, which has no pieces between 8 pixels and a full block. */
    private static final double CARVED_LEVEL = 0.45;
    private static final double UPRIGHT = 0.88;
    /** Radius from which a chained piece is 6 pixels thick instead of 4, halfway between the two, and then 8. */
    private static final double THICK = 5 / 32.0;
    private static final double THICKEST = 7 / 32.0;
    /** How much a chain prefers to start from a fork. */
    private static final double FORK_GAIN = 1.5;
    /** Out of 100 thin pieces in the outer half of a branch, how many carry twigs. */
    private static final int TWIGS = 35;
    /** How far a chain may wander from its branch, in blocks. */
    private static final double STRAY = 1.1;
    /** The same where that finds no way, as the wood a branch grows from may have wandered too. */
    private static final double WIDE_STRAY = 2.3;
    /** Gap to other wood, in blocks, under which a branch counts as running beside it. */
    private static final double TANGLED = 1.9;
    private static final double MOSTLY = 0.5;
    /** Points to either side a branch's line is evened out over, as pieces only show a small kink as a zigzag. */
    private static final int EVEN = 12;
    /** Length in blocks up to which the rest of a blocked branch is left out. */
    private static final double SCRAP = 3;
    /** How much a chain avoids turning. */
    private static final double BEND = 1.2;
    /** How much to avoid each jointed branch beside the chain, which grabs it without belonging to it. */
    private static final double WEB = 1;
    /** Farthest from other wood a chain may start, as some pieces reach back past their start. */
    private static final double REACHING = 0.6;
    private static final double SAMPLE = 0.25;
    private static final double ROOT_RADIUS = 0.6;
    private static final int MAX_JOINS = 20;
    /** Pieces from which a loose bough is tied on with thick pieces. */
    private static final int THICK_BOUGH = 8;
    private static final double LONGEST_TETHER = 12;
    private static final int MAX_TETHERS = 30;
    private static final List<int[]> AROUND = around();
    /** The four sides from north on, as steps along x and z. */
    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private final WoodContext context;
    private final ShapeGrid grid;
    private final GenerationBudget budget;
    private final ConquestWood wood;
    private final ShapeGrid.VoxelTest buried;
    private final Map<Integer, List<Step>> steps = new HashMap<>();
    private double stray = STRAY;
    /** Whether the branch being placed may end in twigs. */
    private boolean twiggy;
    /** Path ids of branches that made way for others. */
    private final Set<String> leftOut = new HashSet<>();
    private final Map<Long, long[]> filled = new HashMap<>();
    private final Map<Pair, Boolean> touching = new HashMap<>();
    private static final List<long[]> MASKS = ConquestPiece.CARVED.stream().map(ConquestVoxelizer::mask).toList();

    /** A link walked one way. */
    private record Step(ConquestPiece.Link link, boolean backward, int[] from, int[] to, double length, double[] direction) {
        boolean fromJoint() {
            return backward ? link.toJoint() : link.fromJoint();
        }

        boolean toJoint() {
            return backward ? link.fromJoint() : link.toJoint();
        }
    }

    /** A piece that grows an arm for a chain to start from. */
    private record Swap(int[] cell, ConquestPiece piece) {
    }

    /** One stop of a chain being searched. */
    private static final class Stop {
        final int[] at;
        final double along;
        final double cost;
        final @Nullable Stop before;
        final @Nullable Step step;
        final boolean stem;
        final @Nullable Swap swap;

        Stop(int[] at, double along, double cost, @Nullable Stop before, @Nullable Step step, boolean stem, @Nullable Swap swap) {
            this.swap = swap;
            this.at = at;
            this.along = along;
            this.cost = cost;
            this.before = before;
            this.step = step;
            this.stem = stem;
        }

        int[] cell() {
            return new int[]{(before.at[0] - step.from[0]) / 2, (before.at[1] - step.from[1]) / 2, (before.at[2] - step.from[2]) / 2};
        }
    }

    private ConquestVoxelizer(WoodContext context, ConquestWood wood, ShapeGrid.VoxelTest buried) {
        this.context = context;
        this.buried = buried;
        this.wood = wood;
        grid = context.grid;
        budget = context.budget;
        for (ConquestPiece.Link link : ConquestPiece.LINKS) {
            addStep(link, false);
            if (!link.last()) {
                addStep(link, true);
            }
        }
    }

    /**
     * Places every branch's wood.
     *
     * @param roots  Ground roots as paths of columns, laid into the trunk's base.
     * @param wood   Wood of the whole tree.
     * @param buried Which blocks are below the ground, where no wood goes.
     */
    public static void apply(Skeleton skeleton, SpeciesPreset preset, long seed, ShapeGrid grid, GenerationBudget budget,
                             @Nullable DensityField density, ShapeAvailability availability, List<List<RootPlacer.Column>> roots,
                             ConquestWood wood, ShapeGrid.VoxelTest buried) {
        skeleton = WoodVoxelizer.woodOnly(skeleton, preset);
        ConquestVoxelizer voxelizer = new ConquestVoxelizer(
                new WoodContext(skeleton, preset, seed, grid, budget, density, availability, false), wood, buried);
        for (Branch branch : skeleton.branches()) {
            voxelizer.fillBranch(branch);
        }
        roots.forEach(voxelizer::fillRoot);
        voxelizer.filled.keySet().removeIf(key -> buried.matches(ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key)));
        voxelizer.carve();
        voxelizer.join();
        // Bigger branches first, so it is the small ones that make way in a crowded crown.
        skeleton.branches().stream().sorted(Comparator.comparingInt(Branch::level)).forEach(voxelizer::chain);
        voxelizer.join();
        voxelizer.tether();
        voxelizer.dropLoose();
        voxelizer.roughen();
    }

    private static List<int[]> around() {
        List<int[]> sides = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            if (i != 13) {
                sides.add(new int[]{i % 3 - 1, i / 9 - 1, i / 3 % 3 - 1});
            }
        }
        return sides;
    }

    private void addStep(ConquestPiece.Link link, boolean backward) {
        int[] from = backward ? link.to() : link.from();
        int[] to = backward ? link.from() : link.to();
        double[] d = {(to[0] - from[0]) / 2.0, (to[1] - from[1]) / 2.0, (to[2] - from[2]) / 2.0};
        double length = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        steps.computeIfAbsent(parity(from), key -> new ArrayList<>()).add(new Step(link, backward, from, to, length,
                new double[]{d[0] / length, d[1] / length, d[2] / length}));
    }

    private static int parity(int[] at) {
        return (at[0] & 1) | (at[1] & 1) << 1 | (at[2] & 1) << 2;
    }

    // Thick wood

    private static long[] mask(ConquestPiece piece) {
        long[] mask = new long[GRID];
        for (int i = 0; i < GRID * GRID * GRID; i++) {
            if (piece.distance((i % GRID + 0.5) / GRID, (i / (GRID * GRID) + 0.5) / GRID, (i / GRID % GRID + 0.5) / GRID) <= 0) {
                mask[i >> 6] |= 1L << (i & 63);
            }
        }
        return mask;
    }

    private void fillBranch(Branch branch) {
        List<Node> nodes = branch.nodes();
        FlareField flare = new FlareField(branch, context.flares(branch), context.scale(), new ParamResolver(context.seed),
                context.seed);
        double arc = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double length = b.position().sub(a.position()).length();
            if (thick(a, b, flare, arc)) {
                fill(a, b, length, arc, flare, branch.level() == 0 && i == 0);
            }
            arc += length;
        }
    }

    /** Whether a branch mostly runs right beside wood that is already there, where it would only make a tangle. */
    private boolean tangled(Line line, double carvedTo) {
        int from = (int) ((carvedTo + 1.5) / SAMPLE);
        int beside = 0;
        for (int i = from; i < line.points.length; i++) {
            beside += besideWood(line.points[i]) ? 1 : 0;
        }
        return beside > (line.points.length - from) * MOSTLY;
    }

    private boolean besideWood(double[] p) {
        for (int y = (int) Math.floor(p[1] - TANGLED); y <= p[1] + TANGLED; y++) {
            for (int z = (int) Math.floor(p[2] - TANGLED); z <= p[2] + TANGLED; z++) {
                for (int x = (int) Math.floor(p[0] - TANGLED); x <= p[0] + TANGLED; x++) {
                    if (grid.get(x, y, z) instanceof Shape.Piece piece
                            && piece.piece().distance(p[0] - x, p[1] - y, p[2] - z) < TANGLED) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean thick(Node a, Node b, FlareField flare, double arc) {
        Vector3d way = b.position().sub(a.position());
        return a.radius() * flare.maximumScale(arc)
                >= (Math.abs(way.y()) >= UPRIGHT * way.length() ? CARVED_UPRIGHT : CARVED_LEVEL);
    }

    private void fillRoot(List<RootPlacer.Column> path) {
        // Each point is the middle of its neighbours, so the root winds instead of stepping from block to block.
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) {
            Vector3d sum = Vector3d.ZERO;
            int count = 0;
            for (int j = Math.max(0, i - 1); j <= Math.min(path.size() - 1, i + 1); j++) {
                RootPlacer.Column column = path.get(j);
                sum = sum.add(new Vector3d(column.x() + 0.5, column.ground() + (column.height() - 1) * 0.5, column.z() + 0.5));
                count++;
            }
            nodes.add(new Node(sum.scale(1.0 / count), ROOT_RADIUS * (1.5 - (double) i / path.size())));
        }
        for (int i = 0; i + 1 < nodes.size(); i++) {
            fill(nodes.get(i), nodes.get(i + 1), nodes.get(i + 1).position().sub(nodes.get(i).position()).length(), 0, null, false);
        }
    }

    private void fill(Node a, Node b, double length, double arc, @Nullable FlareField flare, boolean flatBase) {
        Vector3d p = a.position();
        Vector3d q = b.position();
        double reach = Math.max(a.radius(), b.radius()) * (flare == null ? 1 : flare.maximumScale(arc));
        if (!(reach <= GenerationBudget.WORLD_LIMIT)) {
            throw new GenerationLimitException("wood radius is too large");
        }
        budget.charge(4 * (Math.abs(q.x() - p.x()) + 2 * reach + 2) * (Math.abs(q.y() - p.y()) + 2 * reach + 2)
                * (Math.abs(q.z() - p.z()) + 2 * reach + 2));
        Vector3d ab = q.sub(p);
        double squaredLength = Math.max(1e-12, length * length);
        for (int y = (int) Math.floor(Math.min(p.y(), q.y()) - reach); y <= Math.max(p.y(), q.y()) + reach; y++) {
            for (int z = (int) Math.floor(Math.min(p.z(), q.z()) - reach); z <= Math.max(p.z(), q.z()) + reach; z++) {
                for (int x = (int) Math.floor(Math.min(p.x(), q.x()) - reach); x <= Math.max(p.x(), q.x()) + reach; x++) {
                    double u = Math.clamp(((x + 0.5 - p.x()) * ab.x() + (y + 0.5 - p.y()) * ab.y() + (z + 0.5 - p.z()) * ab.z())
                            / squaredLength, 0, 1);
                    double dx = x + 0.5 - p.x() - ab.x() * u;
                    double dy = y + 0.5 - p.y() - ab.y() * u;
                    double dz = z + 0.5 - p.z() - ab.z() * u;
                    if (dx * dx + dy * dy + dz * dz > (reach + 0.87) * (reach + 0.87)) {
                        continue;
                    }
                    fillCell(x, y, z, a, b, ab, squaredLength, length, arc, flare, flatBase);
                }
            }
        }
    }

    private void fillCell(int x, int y, int z, Node a, Node b, Vector3d ab, double squaredLength, double length, double arc,
                          @Nullable FlareField flare, boolean flatBase) {
        long[] mask = filled.computeIfAbsent(ShapeGrid.key(x, y, z), key -> new long[GRID]);
        for (int i = 0; i < GRID * GRID * GRID; i++) {
            if ((mask[i >> 6] >>> (i & 63) & 1) != 0) {
                continue;
            }
            double cx = x + (i % GRID + 0.5) / GRID - a.position().x();
            double cy = y + (i / (GRID * GRID) + 0.5) / GRID - a.position().y();
            double cz = z + (i / GRID % GRID + 0.5) / GRID - a.position().z();
            double raw = (cx * ab.x() + cy * ab.y() + cz * ab.z()) / squaredLength;
            if (flatBase && raw < 0) {
                continue;
            }
            double u = Math.clamp(raw, 0, 1);
            double dx = cx - ab.x() * u;
            double dy = cy - ab.y() * u;
            double dz = cz - ab.z() * u;
            double radius = a.radius() + (b.radius() - a.radius()) * u;
            if (flare != null) {
                radius *= flare.scale(arc + u * length, dx, dz);
            }
            if (dx * dx + dy * dy + dz * dz <= radius * radius) {
                mask[i >> 6] |= 1L << (i & 63);
            }
        }
    }

    private void carve() {
        Set<Integer> feet = feet();
        filled.forEach((key, wanted) -> {
            int best = 0;
            for (long word : wanted) {
                best += Long.bitCount(word);
            }
            // Air first: a block with only a sliver of wood stays empty.
            ConquestPiece chosen = null;
            for (int i = 0; i < MASKS.size() && best > 0; i++) {
                ConquestPiece piece = ConquestPiece.CARVED.get(i);
                if (feet.contains(ShapeGrid.keyY(key)) && !piece.full() && !ConquestPiece.STUMPS.containsKey(piece)) {
                    // The lowest row is full blocks and stumps, so a flare ends in rough feet and not in a flat wall.
                    continue;
                }
                int wrong = 0;
                long[] mask = MASKS.get(i);
                for (int word = 0; word < GRID && wrong < best; word++) {
                    wrong += Long.bitCount(mask[word] ^ wanted[word]);
                }
                if (wrong < best) {
                    best = wrong;
                    chosen = piece;
                }
            }
            if (chosen != null) {
                grid.put(ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key), new Shape.Piece(wood, chosen));
            }
        });
        context.checkVoxelLimit();
    }

    /** Two pieces and the way from one to the other. */
    private record Pair(ConquestPiece a, ConquestPiece b, int dx, int dy, int dz) {
    }

    private boolean touch(ConquestPiece a, ConquestPiece b, int dx, int dy, int dz) {
        return touching.computeIfAbsent(new Pair(a, b, dx, dy, dz), pair -> a.touches(b, dx, dy, dz));
    }

    /** Every piece's group of pieces that touch each other. */
    private Map<Long, Integer> groups() {
        Map<Long, Integer> groups = new HashMap<>();
        int[] count = {0};
        grid.forEachSorted((x, y, z, shape) -> {
            if (groups.containsKey(ShapeGrid.key(x, y, z))) {
                return;
            }
            int group = count[0]++;
            ArrayDeque<int[]> queue = new ArrayDeque<>(List.of(new int[]{x, y, z}));
            groups.put(ShapeGrid.key(x, y, z), group);
            while (!queue.isEmpty()) {
                int[] at = queue.poll();
                ConquestPiece piece = ((Shape.Piece) grid.get(at[0], at[1], at[2])).piece();
                for (int[] side : AROUND) {
                    int[] next = {at[0] + side[0], at[1] + side[1], at[2] + side[2]};
                    long key = ShapeGrid.key(next[0], next[1], next[2]);
                    if (!groups.containsKey(key) && grid.get(next[0], next[1], next[2]) instanceof Shape.Piece other
                            && touch(piece, other.piece(), side[0], side[1], side[2])) {
                        groups.put(key, group);
                        queue.add(next);
                    }
                }
            }
        });
        return groups;
    }

    /**
     * Swaps or adds the piece that spoils the fit least wherever carved wood that should be one ends up apart.
     */
    private void join() {
        for (int round = 0; round < MAX_JOINS; round++) {
            Map<Long, Integer> groups = groups();
            if (groups.values().stream().distinct().count() < 2) {
                return;
            }
            Map<Integer, Long> best = new TreeMap<>();
            Map<Integer, ConquestPiece> pieces = new HashMap<>();
            Map<Integer, Integer> costs = new HashMap<>();
            for (long key : filled.keySet().stream().sorted().toList()) {
                join(key, groups, best, pieces, costs);
            }
            if (best.isEmpty()) {
                return;
            }
            Set<Integer> moved = new HashSet<>();
            best.forEach((group, key) -> {
                // One change beside another could undo it, so neighbouring groups wait for the next round.
                if (moved.add(group)) {
                    grid.put(ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key), new Shape.Piece(wood, pieces.get(group)));
                    Integer own = groups.get(key);
                    if (own != null) {
                        moved.add(own);
                    }
                }
            });
        }
    }

    private void join(long key, Map<Long, Integer> groups, Map<Integer, Long> best, Map<Integer, ConquestPiece> pieces,
                      Map<Integer, Integer> costs) {
        int x = ShapeGrid.keyX(key);
        int y = ShapeGrid.keyY(key);
        int z = ShapeGrid.keyZ(key);
        ConquestPiece here = grid.get(x, y, z) instanceof Shape.Piece piece ? piece.piece() : null;
        Integer own = groups.get(key);
        Map<Integer, List<int[]>> beside = new TreeMap<>();
        for (int[] side : AROUND) {
            Integer group = groups.get(ShapeGrid.key(x + side[0], y + side[1], z + side[2]));
            if (group != null && (!group.equals(own) || touch(here, pieceAt(x, y, z, side), side[0], side[1], side[2]))) {
                beside.computeIfAbsent(group, g -> new ArrayList<>()).add(side);
            }
        }
        if (own == null ? beside.size() < 2 : beside.keySet().stream().allMatch(own::equals)) {
            return;
        }
        long[] wanted = filled.getOrDefault(key, new long[GRID]);
        // Best fit first, so the search ends at the first piece that joins every group.
        int[] fits = new int[MASKS.size()];
        for (int i = 0; i < fits.length; i++) {
            int cost = 0;
            for (int word = 0; word < GRID; word++) {
                cost += Long.bitCount(MASKS.get(i)[word] ^ wanted[word]);
            }
            fits[i] = cost * fits.length + i;
        }
        Arrays.sort(fits);
        for (int fit : fits) {
            ConquestPiece piece = ConquestPiece.CARVED.get(fit % fits.length);
            int cost = fit / fits.length;
            int limit = 0;
            for (int group : beside.keySet()) {
                limit = Math.max(limit, costs.getOrDefault(group, Integer.MAX_VALUE));
            }
            if (cost >= limit) {
                return;
            }
            Set<Integer> reached = new TreeSet<>();
            boolean holds = true;
            for (Map.Entry<Integer, List<int[]>> entry : beside.entrySet()) {
                boolean mine = entry.getKey().equals(own);
                long count = entry.getValue().stream()
                        .filter(side -> touch(piece, pieceAt(x, y, z, side), side[0], side[1], side[2])).count();
                holds &= !mine || count == entry.getValue().size();
                if (count > 0) {
                    reached.add(entry.getKey());
                }
            }
            if (own != null) {
                reached.add(own);
            }
            if (!holds || reached.size() < 2) {
                continue;
            }
            for (int group : reached) {
                if (cost < costs.getOrDefault(group, Integer.MAX_VALUE)) {
                    costs.put(group, cost);
                    best.put(group, key);
                    pieces.put(group, piece);
                }
            }
        }
    }

    private ConquestPiece pieceAt(int x, int y, int z, int[] side) {
        return ((Shape.Piece) grid.get(x + side[0], y + side[1], z + side[2])).piece();
    }

    /** Takes out whatever even a tether could not tie to the foot of the tree, so nothing floats. */
    private void dropLoose() {
        Map<Long, Integer> groups = groups();
        Set<Integer> kept = kept(groups);
        if (groups.values().stream().allMatch(kept::contains)) {
            return;
        }
        grid.removeIf((x, y, z) -> !kept.contains(groups.get(ShapeGrid.key(x, y, z))));
        settle();
        dropLoose();
    }

    /** The groups that hold a trunk's foot. */
    private Set<Integer> kept(Map<Long, Integer> groups) {
        Set<Integer> kept = new HashSet<>();
        for (Branch branch : context.skeleton.branches()) {
            if (branch.level() == 0) {
                branch.nodes().stream().map(node -> groups.get(ShapeGrid.key((int) Math.floor(node.position().x()),
                                (int) Math.floor(node.position().y()), (int) Math.floor(node.position().z()))))
                        .filter(Objects::nonNull).findFirst().ifPresent(kept::add);
            }
        }
        if (kept.isEmpty() && !groups.isEmpty()) {
            // The chain of a thin trunk can run beside its line.
            kept.add(groups.get(Collections.min(groups.keySet(), Comparator.comparingInt(ShapeGrid::keyY).thenComparing(key -> key))));
        }
        return kept;
    }

    // Jointed branches and stumps

    /** Shapes every jointed branch by what is around it, as the game would. */
    private void settle() {
        List<int[]> cells = new ArrayList<>();
        grid.forEachSorted((x, y, z, shape) -> cells.add(new int[]{x, y, z}));
        cells.forEach(cell -> settle(cell[0], cell[1], cell[2]));
    }

    private void settle(int x, int y, int z) {
        int size = jointAt(x, y, z);
        if (size < 0) {
            return;
        }
        int arms = 0;
        for (int q = 0; q < 4; q++) {
            if (jointAt(x + SIDES[q][0], y, z + SIDES[q][1]) >= 0) {
                arms |= 1 << q;
            }
        }
        grid.put(x, y, z, new Shape.Piece(wood, ConquestPiece.joint(size, arms, carriesPost(x, y - 1, z))));
    }

    private int jointAt(int x, int y, int z) {
        return grid.get(x, y, z) instanceof Shape.Piece piece ? piece.piece().jointSize() : -1;
    }

    /** Whether a jointed branch above this block keeps its post when it has arms. */
    private boolean carriesPost(int x, int y, int z) {
        return grid.get(x, y, z) instanceof Shape.Piece piece && (piece.piece().full() || piece.piece().jointSize() >= 0);
    }

    /** Swaps the upright pieces a trunk stands on for stumps. */
    private void roughen() {
        Set<Integer> feet = feet();
        List<int[]> cells = new ArrayList<>();
        grid.forEachSorted((x, y, z, shape) -> {
            if (feet.contains(y) && grid.get(x, y - 1, z) == null) {
                cells.add(new int[]{x, y, z});
            }
        });
        for (int[] cell : cells) {
            ConquestPiece stump = ConquestPiece.STUMPS.get(((Shape.Piece) grid.get(cell[0], cell[1], cell[2])).piece());
            if (stump != null) {
                grid.put(cell[0], cell[1], cell[2], new Shape.Piece(wood, stump));
            }
        }
    }

    /** The rows trunks stand on. */
    private Set<Integer> feet() {
        Set<Integer> feet = new HashSet<>();
        for (Branch branch : context.skeleton.branches()) {
            if (branch.level() == 0) {
                feet.add((int) Math.floor(branch.nodes().getFirst().position().y()));
            }
        }
        return feet;
    }

    // Thin wood

    private void chain(Branch branch) {
        List<Node> nodes = branch.nodes();
        FlareField flare = new FlareField(branch, context.flares(branch), context.scale(), new ParamResolver(context.seed),
                context.seed);
        int first = 0;
        double carvedTo = 0;
        double arc = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            if (thick(nodes.get(i), nodes.get(i + 1), flare, arc)) {
                first = i + 1;
            }
            arc += nodes.get(i + 1).position().sub(nodes.get(i).position()).length();
            if (first == i + 1) {
                carvedTo = arc;
            }
        }
        int last = Math.min(context.canopyEnd(branch), context.impliedStart(branch));
        if (first >= last) {
            return;
        }
        Line line = Line.along(nodes.subList(0, last + 1));
        if (branch.level() > 1 && tangled(line, carvedTo)) {
            leftOut.add(branch.pathId());
            return;
        }
        // With no wood to grow from yet, a thin trunk or a shrub's first stem starts on the ground.
        boolean grounded = grid.isEmpty() || branch.level() == 0 && first == 0;
        twiggy = TreeRandom.forPath(context.seed, branch.pathId() + "#twigs").nextDouble() < context.settings.conquestTwigAmount();
        stray = STRAY;
        Stop end = search(line, grounded, carvedTo);
        if (end == null) {
            stray = WIDE_STRAY;
            end = search(line, grounded, carvedTo);
            stray = STRAY;
        }
        if (end != null) {
            place(end, line);
        } else if (leftOut.contains(branch.parentPathId())) {
            leftOut.add(branch.pathId());
            return;
        }
        // Where other wood is in the way the branch goes on past it, and is tied to the wood when all of it is placed.
        double done = end == null ? carvedTo : end.along;
        while (done < line.length() - SCRAP) {
            line = new Line(Arrays.copyOfRange(line.points, (int) (done / SAMPLE), line.points.length));
            end = search(line, true, 0);
            if (end != null) {
                place(end, line);
            }
            done = Math.max(1, end == null ? 0 : end.along);
        }
    }

    /** The branch as evenly spaced points. */
    private static final class Line {
        final double[][] points;
        final double[] radii;

        static Line along(List<Node> nodes) {
            List<double[]> at = new ArrayList<>();
            double left = 0;
            for (int i = 0; i + 1 < nodes.size(); i++) {
                Vector3d a = nodes.get(i).position();
                Vector3d b = nodes.get(i + 1).position();
                double length = b.sub(a).length();
                double t = left;
                for (; t < length; t += SAMPLE) {
                    Vector3d p = a.lerp(b, t / length);
                    at.add(new double[]{p.x(), p.y(), p.z(),
                            nodes.get(i).radius() + (nodes.get(i + 1).radius() - nodes.get(i).radius()) * t / length});
                }
                left = t - length;
            }
            Node end = nodes.getLast();
            at.add(new double[]{end.position().x(), end.position().y(), end.position().z(), end.radius()});
            double[][] points = new double[at.size()][4];
            for (int i = 0; i < points.length; i++) {
                int reach = Math.min(EVEN, Math.min(i, points.length - 1 - i));
                for (int j = i - reach; j <= i + reach; j++) {
                    for (int k = 0; k < 4; k++) {
                        points[i][k] += at.get(j)[k] / (2 * reach + 1);
                    }
                }
            }
            return new Line(points);
        }

        Line(double[][] points) {
            this.points = points;
            radii = Arrays.stream(points).mapToDouble(p -> p[3]).toArray();
        }

        double length() {
            return (points.length - 1) * SAMPLE;
        }

        /** Where between two distances along it the line comes closest: {along, distance}. */
        double[] closest(double x, double y, double z, double from, double to) {
            int low = Math.clamp((int) Math.floor(from / SAMPLE), 0, points.length - 1);
            int high = Math.clamp((int) Math.ceil(to / SAMPLE), low, points.length - 1);
            double best = Double.POSITIVE_INFINITY;
            int at = low;
            for (int i = low; i <= high; i++) {
                double[] p = points[i];
                double squared = (p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y) + (p[2] - z) * (p[2] - z);
                if (squared < best) {
                    best = squared;
                    at = i;
                }
            }
            return new double[]{at * SAMPLE, Math.sqrt(best)};
        }

        /** The direction over the next block or so, so small kinks do not count. */
        double[] heading(double along) {
            int a = Math.clamp((int) (along / SAMPLE) - 2, 0, points.length - 1);
            int b = Math.min(points.length - 1, a + 6);
            a = Math.max(0, b - 6);
            double[] d = {points[b][0] - points[a][0], points[b][1] - points[a][1], points[b][2] - points[a][2]};
            double length = Math.max(1e-9, Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]));
            return new double[]{d[0] / length, d[1] / length, d[2] / length};
        }
    }

    private @Nullable Stop search(Line line, boolean grounded, double carvedTo) {
        PriorityQueue<Stop> open = new PriorityQueue<>(Comparator.comparingDouble((Stop stop) -> stop.cost - stop.along)
                .thenComparingInt(stop -> stop.at[1]).thenComparingInt(stop -> stop.at[0]).thenComparingInt(stop -> stop.at[2]));
        start(line, grounded, carvedTo, open);
        // A stop on a jointed piece can go on where others cannot, so the two kinds are kept apart.
        Set<Long> joints = new HashSet<>();
        Set<Long> others = new HashSet<>();
        Stop farthest = null;
        double goal = line.length() - 0.4;
        while (!open.isEmpty()) {
            Stop stop = open.poll();
            Set<Long> done = stop.step != null && stop.step.link.joint() ? joints : others;
            if (!done.add(ShapeGrid.key(stop.at[0], stop.at[1], stop.at[2]))) {
                continue;
            }
            budget.charge(20);
            boolean finished = stop.step != null && !stop.step.toJoint();
            if (finished && (farthest == null || stop.along > farthest.along)) {
                farthest = stop;
            }
            if (finished && stop.along >= goal) {
                return stop;
            }
            if (stop.step != null && stop.step.link.last()) {
                continue;
            }
            for (Step step : steps.getOrDefault(parity(stop.at), List.of())) {
                advance(line, stop, step, grounded, open);
            }
        }
        return farthest;
    }

    private void start(Line line, boolean grounded, double carvedTo, PriorityQueue<Stop> open) {
        // The part of the branch inside the wood it grows from needs no pieces of its own.
        int out = Math.min(line.points.length - 1, (int) Math.ceil(carvedTo / SAMPLE));
        while (out > 0 && !inWood(line.points[out])) {
            out--;
        }
        while (out < line.points.length - 1 && inWood(line.points[out])) {
            out++;
        }
        double[] p = line.points[out];
        double window = out * SAMPLE + 1;
        int around = (int) Math.ceil(2 * stray);
        for (int y = (int) Math.floor(2 * p[1]) - around; y <= 2 * p[1] + around; y++) {
            for (int z = (int) Math.floor(2 * p[2]) - around; z <= 2 * p[2] + around; z++) {
                for (int x = (int) Math.floor(2 * p[0]) - around; x <= 2 * p[0] + around; x++) {
                    double[] close = line.closest(x / 2.0, y / 2.0, z / 2.0, 0, window);
                    if (close[1] > stray) {
                        continue;
                    }
                    double gap = grounded ? 0 : gap(x, y, z);
                    if (gap <= REACHING) {
                        open.add(new Stop(new int[]{x, y, z}, close[0], close[0] + 2 * close[1] + 3 * gap, null, null, false, null));
                    }
                }
            }
        }
        startForks(line, p, window, open);
    }

    private void startForks(Line line, double[] p, double window, PriorityQueue<Stop> open) {
        for (int y = (int) Math.floor(p[1]) - 2; y <= p[1] + 1; y++) {
            for (int z = (int) Math.floor(p[2]) - 2; z <= p[2] + 2; z++) {
                for (int x = (int) Math.floor(p[0]) - 2; x <= p[0] + 2; x++) {
                    if (!(grid.get(x, y, z) instanceof Shape.Piece piece)) {
                        continue;
                    }
                    for (ConquestPiece.Fork fork : ConquestPiece.FORKS.getOrDefault(piece.piece(), List.of())) {
                        int[] at = {2 * x + fork.at()[0], 2 * y + fork.at()[1], 2 * z + fork.at()[2]};
                        double[] close = line.closest(at[0] / 2.0, at[1] / 2.0, at[2] / 2.0, 0, window);
                        if (close[1] <= STRAY) {
                            open.add(new Stop(at, close[0], close[0] + 2 * close[1] - FORK_GAIN, null, null, false,
                                    new Swap(new int[]{x, y, z}, fork.piece())));
                        }
                    }
                }
            }
        }
    }

    private boolean inWood(double[] point) {
        return grid.get((int) Math.floor(point[0]), (int) Math.floor(point[1]), (int) Math.floor(point[2])) != null;
    }

    /** Distance from a half-block point to the nearest wood already placed. */
    private double gap(int x, int y, int z) {
        double best = Double.POSITIVE_INFINITY;
        for (int cy = Math.floorDiv(y - 1, 2); cy <= Math.floorDiv(y, 2); cy++) {
            for (int cz = Math.floorDiv(z - 1, 2); cz <= Math.floorDiv(z, 2); cz++) {
                for (int cx = Math.floorDiv(x - 1, 2); cx <= Math.floorDiv(x, 2); cx++) {
                    if (grid.get(cx, cy, cz) instanceof Shape.Piece piece) {
                        best = Math.min(best, piece.piece().distance(x / 2.0 - cx, y / 2.0 - cy, z / 2.0 - cz));
                    }
                }
            }
        }
        return best;
    }

    /** The way out of a cell through the start of a step that needs a jointed branch there. */
    private static int[] across(Step step) {
        return new int[]{step.from[0] - 1, step.from[1] == 0 ? -1 : 0, step.from[2] - 1};
    }

    /** Whether a chain can start on an arm: the wood there has to grow one without letting go of anything. */
    private boolean meetsJoint(Step step, int[] cell) {
        int[] way = across(step);
        int x = cell[0] + way[0];
        int y = cell[1] + way[1];
        int z = cell[2] + way[2];
        return way[1] != 0 ? carriesPost(x, y, z)
                : grid.get(x, y, z) instanceof Shape.Piece piece && piece.piece().takesArm();
    }

    /**
     * How many jointed branches beside it one here would grab without belonging to them, or -1 when that would bend
     * either away from what it holds on to.
     */
    private int web(Step step, int[] cell, boolean joined) {
        int count = 0;
        for (int[] side : SIDES) {
            boolean own = joined && Arrays.equals(across(step), new int[]{side[0], 0, side[1]});
            if (!own && grid.get(cell[0] + side[0], cell[1], cell[2] + side[1]) instanceof Shape.Piece beside
                    && beside.piece().jointSize() >= 0) {
                if (!beside.piece().takesArm() || !step.link.sizes()[0].takesArm()) {
                    return -1;
                }
                count++;
            }
        }
        return count;
    }

    private static double radius(Line line, double along) {
        return line.radii[(int) Math.min(line.radii.length - 1, along / SAMPLE)];
    }

    /** Whether a piece put here would touch wood that is already there, or the arm its chain starts from. */
    private boolean held(ConquestPiece piece, int[] cell, @Nullable Swap swap) {
        if (swap != null) {
            int dx = swap.cell[0] - cell[0];
            int dy = swap.cell[1] - cell[1];
            int dz = swap.cell[2] - cell[2];
            return Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) == 1 && touch(piece, swap.piece, dx, dy, dz);
        }
        for (int[] side : AROUND) {
            if (grid.get(cell[0] + side[0], cell[1] + side[1], cell[2] + side[2]) instanceof Shape.Piece other
                    && touch(piece, other.piece(), side[0], side[1], side[2])) {
                return true;
            }
        }
        return false;
    }

    private void advance(Line line, Stop stop, Step step, boolean grounded, PriorityQueue<Stop> open) {
        int[] to = {stop.at[0] - step.from[0] + step.to[0], stop.at[1] - step.from[1] + step.to[1],
                stop.at[2] - step.from[2] + step.to[2]};
        double[] end = line.closest(to[0] / 2.0, to[1] / 2.0, to[2] / 2.0, stop.along - 0.5, stop.along + step.length + 0.75);
        if (end[1] > stray || end[0] < stop.along - 0.3) {
            return;
        }
        int[] cell = {(stop.at[0] - step.from[0]) / 2, (stop.at[1] - step.from[1]) / 2, (stop.at[2] - step.from[2]) / 2};
        if (!free(cell)) {
            return;
        }
        boolean joined = stop.step == null && stop.swap == null && step.fromJoint() && meetsJoint(step, cell);
        if (stop.step == null ? step.fromJoint() && !joined
                : step.fromJoint() && !stop.step.link.joint() || stop.step.toJoint() && !step.link.joint()) {
            return;
        }
        int web = step.link.joint() ? web(step, cell, joined) : 0;
        if (web < 0) {
            return;
        }
        boolean stem = false;
        if (stop.step == null && !grounded && !joined && !held(step.link.sizes()[0], cell, stop.swap)) {
            stem = !step.backward && step.link.stem() != null && held(step.link.stem()[0], cell, stop.swap);
            if (!stem) {
                return;
            }
        }
        if (step.link.last() && (radius(line, stop.along) >= THICK || !twiggy && step.link.twigTip())) {
            return;
        }
        Stop next = new Stop(to, end[0], cost(line, stop, step, to, end) + web * WEB, stop, step, stem, null);
        for (Stop earlier = stop; earlier.step != null; earlier = earlier.before) {
            if (Arrays.equals(earlier.cell(), cell)) {
                return;
            }
        }
        open.add(next);
    }

    private boolean free(int[] cell) {
        return grid.get(cell[0], cell[1], cell[2]) == null && !buried.matches(cell[0], cell[1], cell[2]);
    }

    private double cost(Line line, Stop stop, Step step, int[] to, double[] end) {
        double[] middle = line.closest((stop.at[0] + to[0]) / 4.0, (stop.at[1] + to[1]) / 4.0, (stop.at[2] + to[2]) / 4.0,
                stop.along - 0.5, end[0] + 0.5);
        double[] heading = line.heading(middle[0]);
        double[] d = step.direction;
        double aside = 1 - (d[0] * heading[0] + d[1] * heading[1] + d[2] * heading[2]);
        double cost = stop.cost + step.length * (1 + 2 * middle[1] * middle[1] + 2 * end[1] * end[1] + 2 * aside);
        if (stop.step != null) {
            double[] before = stop.step.direction;
            cost += BEND * (1 - (d[0] * before[0] + d[1] * before[1] + d[2] * before[2]));
        }
        return cost + step.link.cost();
    }

    private void place(Stop end, Line line) {
        List<int[]> placed = new ArrayList<>();
        Stop stop = end;
        for (; stop.step != null; stop = stop.before) {
            ConquestPiece.Link link = stop.step.link;
            double radius = radius(line, stop.before.along);
            int size = radius >= THICKEST ? 2 : radius >= THICK ? 1 : 0;
            int[] cell = stop.cell();
            ConquestPiece piece = link.sizes()[size];
            if (stop.stem) {
                piece = link.stem()[Math.min(size, 1)];
            } else if (size == 0 && stop == end && !stop.step.backward && link.tip() != null
                    && (stop.before.step != null || held(link.tip(), cell, stop.before.swap))) {
                piece = link.tip();
            } else if (size == 0 && !link.twigs().isEmpty() && stop.along > line.length() / 2
                    && Math.floorMod(Objects.hash(context.seed, cell[0], cell[1], cell[2]) * 0x9E3779B9 >>> 8, 100) < TWIGS * context.settings.conquestTwigAmount()) {
                piece = link.twigs().getFirst();
            }
            grid.put(cell[0], cell[1], cell[2], new Shape.Piece(wood, piece));
            placed.add(cell);
        }
        if (stop.swap != null) {
            grid.put(stop.swap.cell[0], stop.swap.cell[1], stop.swap.cell[2], new Shape.Piece(wood, stop.swap.piece));
        }
        placed.forEach(this::settleAround);
        context.checkVoxelLimit();
    }

    private void settleAround(int[] cell) {
        settle(cell[0], cell[1], cell[2]);
        settle(cell[0], cell[1] + 1, cell[2]);
        for (int[] side : SIDES) {
            settle(cell[0] + side[0], cell[1], cell[2] + side[1]);
        }
    }

    // Tying loose wood to the rest

    /** Grows a short branch from every loose bough to the nearest other wood. */
    private void tether() {
        for (int round = 0; round < MAX_JOINS; round++) {
            settle();
            Map<Long, Integer> groups = groups();
            Set<Integer> kept = kept(groups);
            Map<Integer, List<Long>> loose = new TreeMap<>();
            groups.forEach((key, group) -> {
                if (!kept.contains(group)) {
                    loose.computeIfAbsent(group, g -> new ArrayList<>()).add(key);
                }
            });
            boolean tied = false;
            for (List<Long> bough : loose.values()) {
                Collections.sort(bough);
                tied |= tether(bough, groups) || swell(bough, groups);
            }
            if (!tied) {
                return;
            }
        }
    }

    /** With wood on all sides there is no room for a branch, so a piece of the bough grows until it touches some. */
    private boolean swell(List<Long> bough, Map<Long, Integer> groups) {
        int own = groups.get(bough.getFirst());
        Map<Integer, Long> best = new HashMap<>();
        Map<Integer, ConquestPiece> pieces = new HashMap<>();
        Map<Integer, Integer> costs = new HashMap<>();
        for (long key : bough) {
            join(key, groups, best, pieces, costs);
        }
        Long key = best.get(own);
        if (key == null) {
            return false;
        }
        int[] cell = {ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key)};
        grid.put(cell[0], cell[1], cell[2], new Shape.Piece(wood, pieces.get(own)));
        settleAround(cell);
        return true;
    }

    private boolean tether(List<Long> bough, Map<Long, Integer> groups) {
        int own = groups.get(bough.getFirst());
        int size = bough.size() >= THICK_BOUGH ? 1 : 0;
        PriorityQueue<Stop> open = new PriorityQueue<>(Comparator.comparingDouble((Stop stop) -> stop.cost)
                .thenComparingInt(stop -> stop.at[1]).thenComparingInt(stop -> stop.at[0]).thenComparingInt(stop -> stop.at[2]));
        Set<Long> starts = new TreeSet<>();
        for (long key : bough) {
            for (int[] side : AROUND) {
                starts.add(ShapeGrid.key(2 * ShapeGrid.keyX(key) + 1 + side[0], 2 * ShapeGrid.keyY(key) + 1 + side[1],
                        2 * ShapeGrid.keyZ(key) + 1 + side[2]));
            }
        }
        for (long key : starts) {
            open.add(new Stop(new int[]{ShapeGrid.keyX(key), ShapeGrid.keyY(key), ShapeGrid.keyZ(key)}, 0, 0, null, null, false, null));
        }
        Set<Long> joints = new HashSet<>();
        Set<Long> others = new HashSet<>();
        int tries = 0;
        while (!open.isEmpty()) {
            Stop stop = open.poll();
            if (stop.stem) {
                // The mark of a way that has arrived.
                List<int[]> placed = new ArrayList<>();
                for (; stop.step != null; stop = stop.before) {
                    int[] cell = stop.cell();
                    grid.put(cell[0], cell[1], cell[2], new Shape.Piece(wood, stop.step.link.sizes()[size]));
                    placed.add(cell);
                }
                placed.forEach(this::settleAround);
                if (holds(bough, own, groups)) {
                    context.checkVoxelLimit();
                    return true;
                }
                // The jointed branches it met changed shape and let go, so another way is tried.
                placed.forEach(cell -> grid.remove(cell[0], cell[1], cell[2]));
                placed.forEach(this::settleAround);
                if (++tries == MAX_TETHERS) {
                    return false;
                }
                continue;
            }
            Set<Long> done = stop.step != null && stop.step.link.joint() ? joints : others;
            if (!done.add(ShapeGrid.key(stop.at[0], stop.at[1], stop.at[2]))) {
                continue;
            }
            budget.charge(20);
            for (Step step : steps.getOrDefault(parity(stop.at), List.of())) {
                tether(stop, step, size, own, groups, open);
            }
        }
        return false;
    }

    /** Whether a whole bough now hangs together with wood that was not part of it. */
    private boolean holds(List<Long> bough, int own, Map<Long, Integer> before) {
        Map<Long, Integer> now = groups();
        int group = now.get(bough.getFirst());
        return bough.stream().allMatch(key -> now.get(key) == group)
                && before.entrySet().stream().anyMatch(old -> old.getValue() != own && now.get(old.getKey()) == group);
    }

    private void tether(Stop stop, Step step, int size, int own, Map<Long, Integer> groups, PriorityQueue<Stop> open) {
        double cost = stop.cost + step.length + step.link.cost();
        if (stop.step != null) {
            double[] d = step.direction;
            double[] before = stop.step.direction;
            cost += BEND * (1 - (d[0] * before[0] + d[1] * before[1] + d[2] * before[2]));
        }
        int[] cell = {(stop.at[0] - step.from[0]) / 2, (stop.at[1] - step.from[1]) / 2, (stop.at[2] - step.from[2]) / 2};
        if (step.link.last() || cost > LONGEST_TETHER || !free(cell)) {
            return;
        }
        boolean joint = step.link.joint();
        boolean joined = stop.step == null && step.fromJoint() && meetsJoint(step, cell);
        if (stop.step == null ? step.fromJoint() && !joined
                : step.fromJoint() && !stop.step.link.joint() || stop.step.toJoint() && !joint) {
            return;
        }
        if (joint && web(step, cell, joined) < 0) {
            return;
        }
        ConquestPiece piece = step.link.sizes()[size];
        boolean holdsOwn = false;
        boolean holdsOther = false;
        for (int[] side : AROUND) {
            Integer group = groups.get(ShapeGrid.key(cell[0] + side[0], cell[1] + side[1], cell[2] + side[2]));
            if (group != null) {
                ConquestPiece other = pieceAt(cell[0], cell[1], cell[2], side);
                // Two jointed branches side by side reach for each other.
                if (joint && side[1] == 0 && side[0] * side[2] == 0 && other.jointSize() >= 0 || touch(piece, other, side[0], side[1], side[2])) {
                    holdsOwn |= group == own;
                    holdsOther |= group != own;
                }
            }
        }
        if (stop.step == null && !holdsOwn) {
            return;
        }
        for (Stop earlier = stop; earlier.step != null; earlier = earlier.before) {
            if (Arrays.equals(earlier.cell(), cell)) {
                return;
            }
        }
        int[] to = {stop.at[0] - step.from[0] + step.to[0], stop.at[1] - step.from[1] + step.to[1],
                stop.at[2] - step.from[2] + step.to[2]};
        open.add(new Stop(to, 0, cost, stop, step, holdsOther, null));
    }
}
