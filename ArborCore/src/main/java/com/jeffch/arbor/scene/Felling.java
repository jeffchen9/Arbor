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

import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.shape.ShapeGrid;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Breaks a living tree's branches apart and lays the pieces on the ground, before any of it becomes blocks. A piece is
 * moved whole, without bending, and rests on the two points of the ground on either side of its middle that hold it up.
 */
public final class Felling {
    /**
     * Stands for the ground torn up with the roots, until whoever places the tree picks a block from the terrain.
     */
    public static final String SOIL = "arbor:soil";
    private static final int HEADINGS = 16;
    /**
     * The steepest a log lies on the ground, as a gradient; on steeper ground it would slide.
     */
    private static final double STEEPEST = 1.2;
    /**
     * How deep a dip a log bridges before it breaks over it, in blocks and as a share of its length.
     */
    private static final double DEEPEST_DIP = 3;
    private static final double DIP_SHARE = 0.2;
    /**
     * Shortest trunk piece or loose branch worth keeping.
     */
    private static final double SHORTEST = 2.5;
    private static final int MOST_LOOSE = 14;

    private final DeadTreeSettings settings;
    private final VoxelSettings shapes;
    private final long seed;
    private final Land land;
    private final @Nullable Vector3d wind;
    private final List<Stem> neighbours;
    /**
     * The lowest and highest x and z of each neighbour's trunk, widened by its thickness.
     */
    private final double[][] bounds;

    private final List<Branch> standing = new ArrayList<>();
    private final List<Branch> fallen = new ArrayList<>();
    private final List<Branch> pieces = new ArrayList<>();
    private final List<Branch> grownAt = new ArrayList<>();
    private final List<int[]> soil = new ArrayList<>();
    /**
     * Where each part of a branch went, by the branch's path.
     */
    private final Map<String, List<Span>> spans = new HashMap<>();
    /**
     * Columns with something lying in them already.
     */
    private final Set<Long> covered = new HashSet<>();
    private int loose;
    private boolean snapped;

    private Felling(DeadTreeSettings settings, VoxelSettings shapes, long seed, Land land, @Nullable Vector3d wind,
                    List<Stem> neighbours) {
        this.settings = settings;
        this.shapes = shapes;
        this.seed = seed;
        this.land = land;
        this.wind = wind;
        this.neighbours = neighbours;
        bounds = neighbours.stream().map(stem -> bounds(stem.nodes())).toArray(double[][]::new);
    }

    private static double[] bounds(List<Node> nodes) {
        double[] box = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (Node node : nodes) {
            box[0] = Math.min(box[0], node.position().x() - node.radius());
            box[1] = Math.min(box[1], node.position().z() - node.radius());
            box[2] = Math.max(box[2], node.position().x() + node.radius());
            box[3] = Math.max(box[3], node.position().z() + node.radius());
        }
        return box;
    }

    /**
     * @param living     The tree as it grew.
     * @param shapes     The design's thicknesses, which splinters are sized by.
     * @param land       The ground and whatever solid stands on it, in the tree's own frame.
     * @param wind       The wind that felled it, or null.
     * @param neighbours The trunks standing nearby, in the tree's own frame.
     */
    public static Felled fell(Skeleton living, DeadTreeSettings settings, VoxelSettings shapes, long seed, Land land,
                              @Nullable Vector3d wind, List<Stem> neighbours) {
        Felling felling = new Felling(settings, shapes, seed, land, wind, neighbours);
        Kind kind = felling.run(living);
        return new Felled(kind, new Skeleton(living.treeHeight(), felling.standing),
                new Skeleton(living.treeHeight(), felling.fallen), felling.pieces, felling.grownAt, felling.soil);
    }

    private Kind pick(TreeRandom random) {
        double roll = random.nextDouble() * (settings.standing() + settings.snapped() + settings.uprooted() + settings.stump());
        if ((roll -= settings.standing()) < 0) {
            return Kind.STANDING;
        }
        if ((roll -= settings.snapped()) < 0) {
            return Kind.SNAPPED;
        }
        return roll - settings.uprooted() < 0 ? Kind.UPROOTED : Kind.STUMP;
    }

    private Kind run(Skeleton living) {
        TreeRandom random = TreeRandom.forPath(seed, "dead");
        Kind kind = pick(random);
        List<Branch> trunks = living.branches().stream().filter(branch -> branch.level() == 0).toList();
        Branch trunk = trunks.get((int) (random.nextDouble() * trunks.size()));
        double length = length(trunk.nodes());
        double lowest = Math.min(0.3, 1.2 / length);
        double cut = switch (kind) {
            case STANDING -> random.chance(0.35) ? 1 : random.range(Math.min(0.9, settings.highestBreak()), 0.95);
            case SNAPPED -> lowest + Math.max(0, settings.highestBreak() - lowest) * Math.pow(random.nextDouble(), 1.4);
            case STUMP -> lowest + Math.max(0, Math.min(0.15, settings.highestBreak()) - lowest) * random.nextDouble();
            case UPROOTED -> 0;
        };
        boolean lies = kind == Kind.SNAPPED || kind == Kind.UPROOTED || kind == Kind.STANDING && random.chance(0.5);
        List<Span> own = new ArrayList<>();
        if (lies && (1 - cut) * length >= SHORTEST) {
            List<Span> log = layTrunk(trunk, cut, kind == Kind.UPROOTED, random);
            if (log.isEmpty() && kind != Kind.STANDING) {
                // Nowhere to fall, so it died on its feet.
                kind = Kind.STANDING;
                cut = random.range(0.6, 1);
            }
            own.addAll(log);
        } else if (cut == 0) {
            kind = Kind.STANDING;
            cut = 1;
        }
        if (cut > 0) {
            Host stays = new Host(null, false, "");
            own.add(new Span(0, cut, stays));
            List<Node> stem = cut < 1 ? part(trunk.nodes(), 0, cut) : trunk.nodes();
            add(standing, trunk, "", stem, stem);
            if (cut < 1) {
                splinter(standing, trunk, "", "#stump", stem.getLast(), Vector3d.UP, random);
            }
        }
        spans.put(trunk.pathId(), own);
        snapped = kind == Kind.SNAPPED;
        for (Branch branch : living.branches()) {
            if (branch == trunk) {
                continue;
            }
            if (branch.level() == 0) {
                otherStem(branch, kind, own);
            } else {
                branch(branch);
            }
        }
        return kind;
    }

    /**
     * The other stems of a clump stand on, are gone with the stump, or come down with an uprooted one.
     */
    private void otherStem(Branch stem, Kind kind, List<Span> main) {
        if (kind == Kind.STUMP) {
            double cut = Math.min(0.3, 1.5 / length(stem.nodes()));
            List<Node> left = part(stem.nodes(), 0, cut);
            add(standing, stem, "", left, left);
            spans.put(stem.pathId(), List.of(new Span(0, cut, new Host(null, false, ""))));
        } else if (kind == Kind.UPROOTED) {
            attach(stem, stem.nodes(), 0, 1, main.getFirst().host(), 0);
        } else {
            add(standing, stem, "", stem.nodes(), stem.nodes());
            spans.put(stem.pathId(), List.of(new Span(0, 1, new Host(null, false, ""))));
        }
    }

    // ---- the trunk

    /**
     * Lays the trunk from a cut on, in one piece or more; empty when there is nowhere for it to go.
     */
    private List<Span> layTrunk(Branch trunk, double cut, boolean uprooted, TreeRandom random) {
        List<Node> log = part(trunk.nodes(), cut, 1);
        Node butt = log.getFirst();
        double radius = Math.max(0.5, butt.radius());
        double plate = uprooted ? Math.clamp(2.2 * butt.radius() + 1.2, 1.6, 5) : 0;
        // Some trunks still rest on their stump.
        boolean hinged = !uprooted && butt.position().y() > 1.6 && butt.position().y() < 0.5 * length(log) && random.chance(0.35);
        double away = hinged ? 0.3 : uprooted ? 1 : radius + random.range(0.4, 2.5);
        double foot = land.top(butt.position().x(), butt.position().z());
        if (Double.isNaN(foot)) {
            return List.of();
        }
        double prop = hinged ? butt.position().y() : uprooted ? foot + 0.4 * plate : Double.NaN;
        Pose best = null;
        boolean leans = false;
        if (random.chance(settings.leaning())) {
            best = lean(log, away, prop, random);
            leans = best != null;
        }
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < HEADINGS && !leans; i++) {
            double heading = 2 * Math.PI * (i + random.nextDouble()) / HEADINGS;
            double chance = random.nextDouble();
            Pose pose = lay(log, butt.position().x() + away * Math.cos(heading), butt.position().z() + away * Math.sin(heading),
                    heading, prop);
            if (pose == null || hits(pose.nodes(), -1)) {
                continue;
            }
            Vector3d tip = pose.nodes().getLast().position();
            double ground = land.top(tip.x(), tip.z());
            double score = chance + 4 * Math.clamp((foot - ground) / Math.max(4, length(log)), -0.5, 0.5);
            if (wind != null) {
                score += 1.2 * (wind.x() * Math.cos(heading) + wind.z() * Math.sin(heading));
            }
            if (score > most) {
                most = score;
                best = pose;
            }
        }
        if (best == null) {
            return List.of();
        }
        List<Double> breaks = new ArrayList<>();
        if (!leans) {
            for (int i = 0; i < 2; i++) {
                double at = random.range(0.25, 0.85);
                if (random.chance(0.6 * settings.trunkBreakage())) {
                    breaks.add(at);
                }
            }
            if (best.sag() > Math.max(DEEPEST_DIP, DIP_SHARE * length(log))) {
                breaks.add(best.weakest());
            }
        }
        Collections.sort(breaks);
        breaks.add(1.0);
        List<Span> result = new ArrayList<>();
        double from = 0;
        double x = Double.NaN;
        double z = 0;
        for (double to : breaks) {
            if (to < 1 && (to - from) * length(log) < SHORTEST || from > 0 && (1 - from) * length(log) < SHORTEST) {
                continue;
            }
            List<Node> part = part(log, from, to);
            Pose pose = best;
            if (from > 0 || to < 1) {
                double heading = best.heading() + (from > 0 ? random.range(-0.3, 0.3) : 0);
                double gap = random.range(0.4, 1.6);
                pose = lay(part, from > 0 ? x + gap * Math.cos(heading) : best.nodes().getFirst().position().x(),
                        from > 0 ? z + gap * Math.sin(heading) : best.nodes().getFirst().position().z(), heading,
                        from > 0 || hinged ? Double.NaN : prop);
                if (pose == null || hits(pose.nodes(), -1)) {
                    // Rolled away.
                    pose = null;
                }
            }
            if (pose != null) {
                Host host = new Host(pose.move(), false, "log" + result.size() + "/");
                Branch laid = add(fallen, trunk, host.name, pose.nodes(), part);
                pieces.add(laid);
                cover(pose.nodes());
                result.add(new Span(cut + from * (1 - cut), cut + to * (1 - cut), host));
                if (from > 0 || !uprooted) {
                    splinter(fallen, trunk, host.name, "#butt", pose.nodes().getFirst(), direction(pose.nodes(), false).scale(-1), random);
                } else {
                    roots(trunk, host.name, pose, plate, random);
                }
                if (to < 1) {
                    splinter(fallen, trunk, host.name, "#tip", pose.nodes().getLast(), direction(pose.nodes(), true), random);
                }
                Vector3d end = pose.nodes().getLast().position();
                x = end.x();
                z = end.z();
            } else if (from == 0) {
                return List.of();
            }
            from = to;
        }
        return result;
    }

    /**
     * The log resting against a neighbour's trunk, or null when none is in reach.
     */
    private @Nullable Pose lean(List<Node> log, double away, double prop, TreeRandom random) {
        Vector3d butt = log.getFirst().position();
        double length = length(log);
        int first = (int) (random.nextDouble() * Math.max(1, neighbours.size()));
        double share = random.range(0.3, 0.7);
        for (int i = 0; i < neighbours.size(); i++) {
            int index = (first + i) % neighbours.size();
            if (!neighbours.get(index).sound()) {
                continue;
            }
            List<Node> other = neighbours.get(index).nodes();
            Vector3d foot = other.getFirst().position();
            double tall = other.getLast().position().y() - foot.y();
            double height = foot.y() + share * tall;
            Node held = at(other, height);
            double dx = held.position().x() - butt.x();
            double dz = held.position().z() - butt.z();
            double apart = Math.hypot(dx, dz);
            // It passes beside the trunk, touching it.
            double beside = held.radius() + radiusAt(log, 0.6) + 0.35;
            if (apart < 3 + away || held.radius() < 0.35 * log.getFirst().radius() || apart > 0.8 * length) {
                continue;
            }
            for (int side = -1; side <= 1; side += 2) {
                double heading = Math.atan2(dz, dx) + side * StrictMath.asin(Math.min(0.9, beside / apart));
                double x = butt.x() + away * Math.cos(heading);
                double z = butt.z() + away * Math.sin(heading);
                double ground = Double.isNaN(prop) ? land.top(x, z) : prop;
                double pitch = StrictMath.atan2(height - ground, apart - away);
                if (Double.isNaN(ground) || pitch < Math.toRadians(20) || pitch > Math.toRadians(68)
                        || (apart - away) / StrictMath.cos(pitch) > 0.9 * length) {
                    continue;
                }
                Move move = turn(log, x, z, heading, pitch);
                double lift = ground + Math.max(0.5, log.getFirst().radius() * 0.6) - move.apply(butt).y();
                move = move.raised(lift);
                List<Node> nodes = moved(log, move);
                boolean clear = nodes.stream().skip(2).allMatch(node -> {
                    double top = land.top(node.position().x(), node.position().z());
                    return !Double.isNaN(top) && node.position().y() > top;
                });
                if (clear && !hits(nodes, index)) {
                    return new Pose(nodes, move, heading, 0, 0.5);
                }
            }
        }
        return null;
    }

    /**
     * Whether a log would lie in a standing trunk.
     *
     * @param except The one it leans on, or -1.
     */
    private boolean hits(List<Node> log, int except) {
        double[] own = bounds(log);
        for (int i = 0; i < neighbours.size(); i++) {
            double[] box = bounds[i];
            // Far enough apart that no part of either comes near the other, which is true of most.
            if (own[0] - box[2] > 1 || own[1] - box[3] > 1 || box[0] - own[2] > 1 || box[1] - own[3] > 1) {
                continue;
            }
            List<Node> other = neighbours.get(i).nodes();
            for (Node node : log) {
                Vector3d p = node.position();
                if (i == except || p.y() > other.getLast().position().y() + 1 || p.y() < other.getFirst().position().y() - 2) {
                    continue;
                }
                Node near = at(other, p.y());
                if (Math.hypot(near.position().x() - p.x(), near.position().z() - p.z()) < near.radius() + node.radius() + 0.5) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Where a piece comes to rest when it starts at a place and points along a heading. Its underside is held by the ground
     * at two points, one on each side of its middle: the edge of the hull over the ground's profile that spans it.
     *
     * @param prop Height its first end is held at, or NaN when that lies on the ground too.
     * @return Null where there is no ground, or it is too steep to stay on.
     */
    private @Nullable Pose lay(List<Node> piece, double x, double z, double heading, double prop) {
        double gradient = 0;
        double sag = 0;
        double weakest = 0.5;
        int count = piece.size();
        for (int round = 0; round < 4; round++) {
            Move move = turn(piece, x, z, heading, StrictMath.atan(gradient));
            double[] along = new double[count];
            double[] needs = new double[count];
            double weight = 0;
            double middle = 0;
            for (int i = 0; i < count; i++) {
                Node node = piece.get(i);
                Vector3d p = move.apply(node.position());
                double top = land.top(p.x(), p.z());
                if (Double.isNaN(top)) {
                    return null;
                }
                along[i] = (p.x() - x) * Math.cos(heading) + (p.z() - z) * Math.sin(heading);
                double rest = top + Math.max(0.5, 0.8 * node.radius());
                if (i == 0 && !Double.isNaN(prop)) {
                    rest = Math.max(rest, prop + Math.max(0.5, 0.8 * node.radius()));
                }
                needs[i] = rest - (p.y() - along[i] * gradient);
                double mass = Math.max(0.01, node.radius() * node.radius());
                weight += mass;
                middle += mass * along[i];
            }
            middle /= weight;
            int[] edge = support(along, needs, middle);
            double span = along[edge[1]] - along[edge[0]];
            gradient = span < 1e-6 ? 0 : (needs[edge[1]] - needs[edge[0]]) / span;
            if (Math.abs(gradient) > STEEPEST) {
                return null;
            }
            sag = 0;
            for (int i = edge[0]; i <= edge[1]; i++) {
                double gap = needs[edge[0]] + gradient * (along[i] - along[edge[0]]) - needs[i];
                if (gap > sag) {
                    sag = gap;
                    weakest = Math.clamp(i / (double) (count - 1), 0.2, 0.8);
                }
            }
        }
        Move move = turn(piece, x, z, heading, StrictMath.atan(gradient));
        double lift = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) {
            Node node = piece.get(i);
            Vector3d p = move.apply(node.position());
            double top = land.top(p.x(), p.z());
            if (Double.isNaN(top)) {
                return null;
            }
            lift = Math.max(lift, top + Math.max(0.5, 0.8 * node.radius()) - p.y());
        }
        move = move.raised(lift);
        return new Pose(moved(piece, move), move, heading, sag, weakest);
    }

    /**
     * The two points of the upper hull on either side of the middle.
     */
    private static int[] support(double[] along, double[] height, double middle) {
        Integer[] order = new Integer[along.length];
        Arrays.setAll(order, i -> i);
        Arrays.sort(order, Comparator.comparingDouble(i -> along[i]));
        List<Integer> hull = new ArrayList<>();
        for (int next : order) {
            while (hull.size() > 1) {
                int b = hull.getLast();
                int a = hull.get(hull.size() - 2);
                if ((along[b] - along[a]) * (height[next] - height[a]) - (height[b] - height[a]) * (along[next] - along[a]) < 0) {
                    break;
                }
                hull.removeLast();
            }
            hull.add(next);
        }
        for (int i = 0; i + 1 < hull.size(); i++) {
            if (along[hull.get(i + 1)] >= middle || i + 2 == hull.size()) {
                int a = hull.get(i);
                int b = hull.get(i + 1);
                return new int[]{Math.min(a, b), Math.max(a, b)};
            }
        }
        return new int[]{0, along.length - 1};
    }

    // ---- branches

    /**
     * Decides what became of one branch: whole, broken part way, a stub or gone, and whether what broke off lies nearby.
     */
    private void branch(Branch branch) {
        spans.put(branch.pathId(), List.of());
        List<Span> parent = spans.get(branch.parentPathId());
        if (parent == null || parent.isEmpty() || branch.nodes().size() < 2) {
            return;
        }
        Host host = null;
        for (Span span : parent) {
            if (branch.parentT() >= span.from() - 1e-9 && branch.parentT() <= span.to()) {
                host = span.host();
            }
        }
        if (host == null) {
            return;
        }
        TreeRandom random = TreeRandom.forPath(seed, branch.pathId() + "#break");
        double length = length(branch.nodes());
        double chance = settings.branchBreakage() * (branch.level() == 1 ? 0.9 : branch.level() == 2 ? 1.05 : 1.25);
        double keep = 1;
        if (host.move == null && snapped && branch.level() == 1 && branch.parentT() > 0.6 * parent.getLast().to()) {
            // The fall takes the limbs next to the break along.
            chance = Math.max(chance, 0.95);
        }
        if (random.chance(Math.min(0.97, host.loose ? 0.5 * chance : chance))) {
            double fate = random.nextDouble();
            double part = random.range(0.25, 0.7);
            keep = fate < 0.3 ? part : fate < 0.6 ? Math.min(0.3, 1.3 / length) : 0;
        }
        List<Span> own = new ArrayList<>();
        double drop = host.lifts.getOrDefault(branch.parentPathId(), new Lift(List.of())).at(branch.nodes().getFirst().position());
        if (keep > 0) {
            attach(branch, keep < 1 ? part(branch.nodes(), 0, keep) : branch.nodes(), 0, keep, host, drop);
            own.addAll(spans.get(branch.pathId()));
        }
        double left = (1 - keep) * length;
        double stays = settings.branchesOnGround() * (branch.level() == 1 ? 1 : 0.35);
        if (left >= SHORTEST && branch.level() <= 2 && !host.loose && loose < MOST_LOOSE && random.chance(stays)) {
            Host lying = scatter(branch, part(branch.nodes(), keep, 1), host, random);
            if (lying != null) {
                own.add(new Span(keep, 1, lying));
            }
        }
        spans.put(branch.pathId(), own);
    }

    /**
     * Keeps part of a branch on whatever it grew on. Where that part would run underground it lies along the ground
     * instead, or ends there if it points down steeply.
     */
    private void attach(Branch branch, List<Node> nodes, double from, double to, Host host, double drop) {
        if (host.move == null) {
            add(standing, branch, "", nodes, nodes);
            spans.put(branch.pathId(), List.of(new Span(from, to, host)));
            return;
        }
        List<Node> laid = new ArrayList<>();
        List<double[]> lifts = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            Vector3d p = host.move.apply(node.position());
            double top = land.top(p.x(), p.z());
            if (Double.isNaN(top)) {
                break;
            }
            double y = p.y() + drop;
            double floor = top + 0.5;
            if (y < floor) {
                if (i > 0) {
                    Vector3d step = p.sub(host.move.apply(nodes.get(i - 1).position()));
                    if (step.y() < -0.75 * step.length() && laid.size() > 1) {
                        break;
                    }
                }
                y = floor;
            }
            laid.add(new Node(new Vector3d(p.x(), y, p.z()), node.radius()));
            lifts.add(new double[]{node.position().x(), node.position().y(), node.position().z(), y - p.y()});
        }
        if (laid.size() < 2) {
            spans.put(branch.pathId(), List.of());
            return;
        }
        host.lifts.put(branch.pathId(), new Lift(lifts));
        add(fallen, branch, host.name, laid, nodes.subList(0, laid.size()));
        double kept = from + (to - from) * (laid.size() - 1) / (nodes.size() - 1);
        spans.put(branch.pathId(), List.of(new Span(from, kept, host)));
    }

    /**
     * Lays a broken-off branch on the ground near where it grew, clear of the log or around the foot of the standing tree;
     * null when there is no room.
     */
    private @Nullable Host scatter(Branch branch, List<Node> nodes, Host host, TreeRandom random) {
        Vector3d start = nodes.getFirst().position();
        Vector3d end = nodes.getLast().position();
        if (host.move != null) {
            start = host.move.apply(start);
            end = host.move.apply(end);
        }
        double outX = end.x() - start.x();
        double outZ = end.z() - start.z();
        double heading = Math.atan2(outZ, outX);
        double reach = random.range(1.2, 4);
        double sideX = Math.cos(heading);
        double sideZ = Math.sin(heading);
        if (host.move != null) {
            // Off to the side of the log it grew on, or either side when it pointed up or down.
            Vector3d log = host.move.along();
            double level = Math.hypot(log.x(), log.z());
            double acrossX = -log.z() / level;
            double acrossZ = log.x() / level;
            double across = outX * acrossX + outZ * acrossZ;
            double side = Math.abs(across) > 0.2 * length(nodes) ? Math.signum(across) : random.chance(0.5) ? 1 : -1;
            sideX = side * acrossX;
            sideZ = side * acrossZ;
            double tilt = random.range(0.3, 1.3);
            heading = Math.atan2(Math.sin(tilt) * sideZ + Math.cos(tilt) * log.z() / level,
                    Math.sin(tilt) * sideX + Math.cos(tilt) * log.x() / level);
        } else {
            reach += random.nextDouble() * Math.hypot(outX, outZ);
            heading += random.range(-1.2, 1.2);
        }
        for (int step = 0; step < 6; step++) {
            double out = reach + step;
            Pose pose = lay(nodes, start.x() + out * sideX, start.z() + out * sideZ, heading + step * random.range(-0.3, 0.3),
                    Double.NaN);
            if (pose == null || pose.sag() > DEEPEST_DIP || hits(pose.nodes(), -1) || crowded(pose.nodes())) {
                continue;
            }
            Host lying = new Host(pose.move(), true, "loose" + loose++ + "/");
            cover(pose.nodes());
            pieces.add(add(fallen, branch, lying.name, pose.nodes(), nodes));
            return lying;
        }
        return null;
    }

    private void cover(List<Node> nodes) {
        for (Node node : nodes) {
            int reach = (int) Math.ceil(node.radius());
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    covered.add(column(node, dx, dz));
                }
            }
        }
    }

    private boolean crowded(List<Node> nodes) {
        return nodes.stream().anyMatch(node -> covered.contains(column(node, 0, 0)))
                || standing.stream().filter(branch -> branch.level() == 0).anyMatch(stem -> {
                    Vector3d foot = stem.nodes().getFirst().position();
                    return nodes.stream().anyMatch(node -> Math.hypot(node.position().x() - foot.x(),
                            node.position().z() - foot.z()) < stem.nodes().getFirst().radius() + 1.2);
                });
    }

    private static long column(Node node, int dx, int dz) {
        return ShapeGrid.key((int) Math.floor(node.position().x()) + dx, 0, (int) Math.floor(node.position().z()) + dz);
    }

    // ---- broken ends and roots

    /**
     * Splinters of uneven length around a broken end.
     *
     * @param out Direction the end faces.
     */
    private void splinter(List<Branch> into, Branch trunk, String piece, String id, Node end, Vector3d out, TreeRandom random) {
        double radius = end.radius();
        Vector3d across = out.cross(Math.abs(out.y()) < 0.9 ? Vector3d.UP : new Vector3d(1, 0, 0)).normalized();
        Vector3d other = out.cross(across).normalized();
        int count = radius < 0.6 ? 1 : 2 + (int) (2 * radius);
        double turn = random.range(0, 2 * Math.PI);
        for (int i = 0; i < count; i++) {
            double angle = turn + 2 * Math.PI * i / count;
            double off = count == 1 ? 0 : radius * random.range(0.4, 0.85);
            double tall = random.range(1.1, 1.8 + radius);
            double thick = i == 0 && radius >= 0.8 ? 1.3 * shapes.fullRadius()
                    : random.chance(0.5) ? 1.2 * shapes.wallRadius() : 0.6 * shapes.wallRadius();
            Vector3d from = end.position().add(across.scale(off * Math.cos(angle))).add(other.scale(off * Math.sin(angle)));
            List<Node> nodes = List.of(new Node(from.sub(out.scale(0.4)), thick), new Node(from.add(out.scale(tall)), thick));
            add(into, new Branch(1, trunk.levelName(), trunk.pathId() + id + "/splinter." + i, trunk.pathId(), 0, nodes), piece,
                    nodes, List.of(end, end));
        }
    }

    /**
     * The torn-out roots at the foot of an uprooted trunk, spread like a wheel, with ground between them.
     */
    private void roots(Branch trunk, String piece, Pose pose, double plate, TreeRandom random) {
        Node foot = pose.nodes().getFirst();
        Vector3d out = direction(pose.nodes(), false).scale(-1);
        Vector3d across = out.cross(Vector3d.UP).normalized();
        Vector3d up = across.cross(out).normalized();
        int count = 6 + (int) (2 * foot.radius());
        double turn = random.range(0, 2 * Math.PI);
        for (int i = 0; i < count; i++) {
            double angle = turn + 2 * Math.PI * (i + random.range(-0.25, 0.25)) / count;
            double length = plate * random.range(0.75, 1.35);
            double back = random.range(0, 0.5);
            double bend = random.range(-0.5, 0.5);
            List<Node> nodes = new ArrayList<>();
            for (int step = 0; step <= 4; step++) {
                double far = length * step / 4;
                double at = angle + bend * step / 4;
                Vector3d p = foot.position().add(across.scale(far * Math.cos(at))).add(up.scale(far * Math.sin(at)))
                        .add(out.scale(0.3 + back * far));
                double top = land.top(p.x(), p.z());
                if (step > 1 && (Double.isNaN(top) || p.y() < top)) {
                    break;
                }
                nodes.add(new Node(p, Math.max(0.08, foot.radius() * 0.5 * (1 - 0.8 * step / 4))));
            }
            if (nodes.size() > 1) {
                add(fallen, new Branch(1, trunk.levelName(), trunk.pathId() + "/root." + i, trunk.pathId(), 0, nodes), piece,
                        nodes, Collections.nCopies(nodes.size(), trunk.nodes().getFirst()));
            }
        }
        int reach = (int) Math.ceil(plate);
        for (int x = -reach; x <= reach; x++) {
            for (int y = -reach; y <= reach; y++) {
                for (int z = -reach; z <= reach; z++) {
                    int[] cell = {(int) Math.floor(foot.position().x()) + x, (int) Math.floor(foot.position().y()) + y,
                            (int) Math.floor(foot.position().z()) + z};
                    Vector3d p = new Vector3d(cell[0] + 0.5, cell[1] + 0.5, cell[2] + 0.5).sub(foot.position());
                    double depth = p.dot(out);
                    double far = p.sub(out.scale(depth)).length();
                    double ragged = TreeRandom.forPath(seed, "soil/" + x + "/" + y + "/" + z).nextDouble();
                    if (depth > -0.6 && depth < 0.9 && far < plate * (0.6 + 0.3 * ragged)
                            && cell[1] + 0.5 >= land.top(cell[0] + 0.5, cell[2] + 0.5)) {
                        soil.add(cell);
                    }
                }
            }
        }
    }

    // ---- lines of nodes

    /**
     * @param grown The same nodes where they were on the living tree, for block rules that go by height.
     */
    private Branch add(List<Branch> into, Branch from, String piece, List<Node> nodes, List<Node> grown) {
        Branch part = new Branch(from.level(), from.levelName(), piece + from.pathId(),
                from.parentPathId() == null ? null : piece + from.parentPathId(), from.parentT(), nodes);
        into.add(part);
        for (int i = 0; i + 1 < nodes.size(); i++) {
            int height = (int) Math.max(0, Math.floor(grown.get(i).position().y()));
            grownAt.add(new Branch(height, "", "", null, 0, List.of(nodes.get(i), nodes.get(i + 1))));
        }
        return part;
    }

    private static List<Node> moved(List<Node> nodes, Move move) {
        return nodes.stream().map(node -> new Node(move.apply(node.position()), node.radius())).toList();
    }

    static double length(List<Node> nodes) {
        double length = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            length += nodes.get(i + 1).position().sub(nodes.get(i).position()).length();
        }
        return length;
    }

    /**
     * Part of a line, between two shares of its length.
     */
    private static List<Node> part(List<Node> nodes, double from, double to) {
        double total = length(nodes);
        List<Node> part = new ArrayList<>();
        double before = 0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double step = b.position().sub(a.position()).length();
            double start = Math.clamp((from * total - before) / Math.max(1e-9, step), 0, 1);
            double end = Math.clamp((to * total - before) / Math.max(1e-9, step), 0, 1);
            if (end > start) {
                if (part.isEmpty()) {
                    part.add(between(a, b, start));
                }
                part.add(between(a, b, end));
            }
            before += step;
        }
        return part;
    }

    private static Node between(Node a, Node b, double t) {
        return new Node(a.position().lerp(b.position(), t), a.radius() + (b.radius() - a.radius()) * t);
    }

    private static double radiusAt(List<Node> nodes, double share) {
        return nodes.get((int) (share * (nodes.size() - 1))).radius();
    }

    /**
     * A trunk's node nearest a height.
     */
    private static Node at(List<Node> trunk, double height) {
        Node nearest = trunk.getFirst();
        for (Node node : trunk) {
            if (Math.abs(node.position().y() - height) < Math.abs(nearest.position().y() - height)) {
                nearest = node;
            }
        }
        return nearest;
    }

    private static Vector3d direction(List<Node> nodes, boolean atEnd) {
        int a = atEnd ? Math.max(0, nodes.size() - 3) : 0;
        int b = atEnd ? nodes.size() - 1 : Math.min(2, nodes.size() - 1);
        return nodes.get(b).position().sub(nodes.get(a).position()).normalized();
    }

    /**
     * The move that puts a piece's first end at a place and points its other end along a heading and pitch.
     */
    private static Move turn(List<Node> piece, double x, double z, double heading, double pitch) {
        Vector3d first = piece.getFirst().position();
        Vector3d axis = piece.getLast().position().sub(first).normalized();
        Vector3d to = new Vector3d(Math.cos(heading) * StrictMath.cos(pitch), StrictMath.sin(pitch),
                Math.sin(heading) * StrictMath.cos(pitch));
        Vector3d around = axis.cross(to);
        double sine = around.length();
        return new Move(first, new Vector3d(x, 0, z), sine < 1e-9 ? Vector3d.UP : around.normalized(), sine, axis.dot(to), to);
    }

    /**
     * What became of a tree.
     */
    public enum Kind {STANDING, SNAPPED, UPROOTED, STUMP}

    /**
     * A trunk standing nearby.
     *
     * @param sound Whether it is alive, so that a log can lean on it.
     */
    public record Stem(List<Node> nodes, boolean sound) {
    }

    /**
     * The top of the ground, or of whatever solid stands on it.
     */
    @FunctionalInterface
    public interface Land {
        /**
         * Height of the lowest free space in a column, or NaN where nothing can lie.
         */
        double top(double x, double z);
    }

    /**
     * @param standing What still stands where it grew.
     * @param fallen   What lies on the ground or leans.
     * @param pieces   The branch each separate fallen piece hangs together by.
     * @param grownAt  Every stretch of both, with the height it had on the living tree as its level.
     * @param soil     Cells of ground held in the roots.
     */
    public record Felled(Kind kind, Skeleton standing, Skeleton fallen, List<Branch> pieces, List<Branch> grownAt,
                         List<int[]> soil) {
    }

    /**
     * A turn about an axis through {@code from}, which ends up at {@code to}.
     */
    private record Move(Vector3d from, Vector3d to, Vector3d axis, double sine, double cosine, Vector3d along) {
        Vector3d apply(Vector3d point) {
            Vector3d q = point.sub(from);
            return to.add(q.scale(cosine)).add(axis.cross(q).scale(sine)).add(axis.scale(axis.dot(q) * (1 - cosine)));
        }

        Move raised(double lift) {
            return new Move(from, to.add(new Vector3d(0, lift, 0)), axis, sine, cosine, along);
        }
    }

    /**
     * @param sag     The deepest gap under the piece between the points that hold it.
     * @param weakest Where along the piece that is, from 0 to 1.
     */
    private record Pose(List<Node> nodes, Move move, double heading, double sag, double weakest) {
    }

    /**
     * Part of a branch, from one share of its length to another, and what carries it.
     */
    private record Span(double from, double to, Host host) {
    }

    /**
     * How far each point of a laid branch was raised to stay above ground, which whatever grows on it follows.
     */
    private record Lift(List<double[]> points) {
        double at(Vector3d p) {
            return points.stream().min(Comparator.comparingDouble(q -> Math.abs(q[0] - p.x()) + Math.abs(q[1] - p.y())
                    + Math.abs(q[2] - p.z()))).map(q -> q[3]).orElse(0.0);
        }
    }

    /**
     * Something branches hang on: the standing part, which has no move, a log or a loose branch.
     */
    private static final class Host {
        private final @Nullable Move move;
        private final boolean loose;
        /** Starts the path of everything in this piece, which keeps separate pieces from being joined up; empty for what stands. */
        private final String name;
        private final Map<String, Lift> lifts = new HashMap<>();

        Host(@Nullable Move move, boolean loose, String name) {
            this.name = name;
            this.move = move;
            this.loose = loose;
        }
    }
}
