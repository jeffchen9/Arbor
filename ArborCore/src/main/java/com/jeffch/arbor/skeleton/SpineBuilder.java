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

package com.jeffch.arbor.skeleton;

import com.jeffch.arbor.math.Frame;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.*;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Grows one branch spine: length, orientation, shaping, limits, radius and removal.
 *
 * <p>A spine is a list of nodes (points with a radius) about one segment length apart. It is built in stages:
 * {@link #grow} walks step by step, turning the heading by gravity, forces, curl, twist and early noise;
 * {@link #deform} then offsets the finished points by path waves, zigzag and late noise, and straightens them in
 * pieces (jink); {@link #applyLimits} cuts the spine at breaks, the height limit and the crown envelope; finally
 * {@link #applyRadius} tapers it and {@link #removed} may prune the whole branch.
 */
public final class SpineBuilder {
    /**
     * Most spine nodes one tree may have.
     */
    public static final int MAX_NODES = 5_000_000;

    /**
     * The middle of the origin block, where the tree's center line starts.
     */
    private static final Vector3d BASE = new Vector3d(0.5, 0, 0.5);
    /**
     * The response a level has to a force it does not list.
     */
    private static final Param FULL_RESPONSE = Param.of(1);
    /**
     * Steering begins once a branch is this far out toward the envelope, as a fraction of the radius there.
     */
    private static final double STEER_START = 0.6;
    /**
     * Blocks inside a crown limit where a branch is stopped, leaving room for its leaves.
     */
    private static final double SHY_INSET = 0.5;
    /**
     * The most, in degrees, a shy branch leaving the trunk turns at its base toward room of its own.
     */
    private static final double ROOM_TURN = 15;
    /**
     * Step in degrees when looking for that room.
     */
    private static final double ROOM_STEP = 5;
    /**
     * The most, in degrees, a shy branch leaving the trunk starts steeper for lack of room ahead.
     */
    private static final double ROOM_RAISE = 35;
    /**
     * The steepest such a branch is ever started, in radians from level.
     */
    private static final double MAX_ELEVATION = StrictMath.toRadians(75);
    /**
     * How far in blocks a half shy branch may grow into the gap around neighbouring blocks: none when fully shy, and
     * ever farther as shyness falls toward 0.
     */
    private static final double INTRUSION = 3;
    /**
     * How far off, in blocks, a branch feels ground ahead of it.
     */
    private static final double GROUND_FEEL = 3;
    /**
     * The most, in blocks, that the ground under one of several trunks may differ from the slope the tree stands on.
     */
    private static final double STEM_STEP = 3;
    private final SpineRequest request;
    private final SpeciesPreset preset;
    private final LevelPreset level;
    private final double scale;
    private final double parentT;
    /**
     * Where the branch starts on its parent as a fraction of the parent's length as grown; {@link #parentT} is the
     * fraction of the parent's uncut length, which the branch's settings vary with.
     */
    private final double attachT;
    private final Frame parentFrame;
    /**
     * Where the branch meets its parent, or the trunk base on the ground.
     */
    private final Vector3d attach;
    /**
     * Whether the crown envelope limits this branch. Trunks and exempt levels ignore it.
     */
    private final boolean usesEnvelope;
    private final CrownEnvelope envelope;
    /**
     * Whether neighbours' crown limits stop this branch. Trunks ignore them.
     */
    private final boolean shy;
    /**
     * Neighbouring blocks this branch keeps clear of, or null when it ignores them (trunks always do).
     */
    private final Surroundings.Neighbours neighbours;
    /**
     * Gap kept from neighbouring blocks.
     */
    private final double gap;
    /**
     * The length before crown shyness cut the branch, or NaN when it did not.
     */
    private double naturalLength = Double.NaN;
    /**
     * The heading at the base, set by {@link #orient}.
     */
    private Vector3d startDirection;
    /**
     * The direction away from the parent at the base, which curl out bends toward.
     */
    private Vector3d startRadial;
    /**
     * The sideways direction at the base, which curl right bends toward.
     */
    private Vector3d startSide;

    /**
     * Works out where the branch attaches: on its parent, or for a trunk at the base (sunk, spread out from the other
     * trunks, and set on sloped ground), and whether the crown envelope limits it.
     *
     * @param request The branch to build and everything it needs.
     */
    private SpineBuilder(SpineRequest request) {
        this.request = request;
        preset = request.preset();
        level = preset.levels().get(request.levelIndex());
        scale = preset.tree().sizeScale();
        parentT = request.placement().t();
        attachT = request.parent() == null ? parentT : request.parent().fromNatural(parentT);
        parentFrame = request.parent() == null
                ? rootFrame(preset, request.resolver())
                : request.parent().frame(attachT);
        attach = request.parent() == null
                ? onGround(trunkOffset())
                : request.parent().point(attachT);
        ShapeControl control = preset.shapeControl();
        usesEnvelope = control.enabled() && request.levelIndex() != 0 && !exemptFromEnvelope();
        envelope = control.envelope(request.seed());
        shy = request.levelIndex() != 0 && request.axis() != null && request.around() != null
                && request.around().crownLimit() != null;
        boolean blockShy = request.levelIndex() != 0 && request.around() != null && request.around().shy();
        neighbours = blockShy ? request.around().neighbours() : null;
        gap = blockShy ? request.around().gap() : 0;
    }

    /**
     * The nodes of one branch, or empty when it has no length or is removed.
     *
     * @param request The branch to build and everything it needs.
     */
    public static Optional<List<Node>> build(SpineRequest request) {
        return grown(request).map(Built::nodes);
    }

    /**
     * The nodes of one branch with its length before crown shyness cut it, or empty when it has no length or is
     * removed.
     *
     * @param request The branch to build and everything it needs.
     */
    public static Optional<Built> grown(SpineRequest request) {
        SpineBuilder builder = new SpineBuilder(request);
        return builder.run().map(nodes -> new Built(nodes, builder.naturalLength));
    }

    /**
     * The root's sampled length, which sets the tree height before any spine is shaped.
     *
     * @param request The root branch's request.
     */
    public static double sampledLength(SpineRequest request) {
        SpineBuilder builder = new SpineBuilder(request);
        return builder.resolveLength(builder.baseRadius());
    }

    /**
     * The frame of the virtual vertical parent of root stems, rotated by the tree roll.
     *
     * @param preset   Preset whose tree roll is used.
     * @param resolver Rolls the tree's variation.
     */
    public static Frame rootFrame(SpeciesPreset preset, ParamResolver resolver) {
        double roll = StrictMath.toRadians(resolver.bind(preset.tree().roll(), "tree.roll", "root").at(0));
        Vector3d normal = new Vector3d(StrictMath.cos(roll), 0, -StrictMath.sin(roll));
        return new Frame(Vector3d.UP, normal, Vector3d.UP.cross(normal));
    }

    /**
     * False for a point with an infinite or undefined coordinate, which extreme settings can produce.
     *
     * @param point Point to check.
     */
    private static boolean finite(Vector3d point) {
        return Double.isFinite(point.x()) && Double.isFinite(point.y()) && Double.isFinite(point.z());
    }

    /**
     * The unit heading a wind force takes on the tree with this seed.
     *
     * @param force A wind force.
     */
    public static Vector3d windHeading(ForceSettings force, long seed) {
        double turn = force.wind().directionVariance() == 0 ? 0 : TreeRandom
                .forPath(seed, "force/" + force.name() + "/heading")
                .range(-force.wind().directionVariance(), force.wind().directionVariance());
        return rotate(force.vector().normalized(), Vector3d.UP, StrictMath.toRadians(turn));
    }

    /**
     * The push of a non-wind force at a point, weakening with distance by its falloff. Direction pushes one way,
     * an attractor pulls toward its position, and curl swirls around its axis through the tree's center.
     *
     * @param force A force other than wind.
     * @param point Where to measure the push.
     */
    private static Vector3d forceAt(ForceSettings force, Vector3d point) {
        Vector3d reference = force.type() == ForceSettings.Type.ATTRACTOR ? force.position() : BASE;
        double distance = point.sub(reference).length();
        double strength = force.strength() / (1 + force.falloff() * distance);
        return switch (force.type()) {
            case DIRECTION, WIND -> force.vector().normalized().scale(strength);
            case ATTRACTOR -> force.position().sub(point).normalized().scale(strength);
            case CURL -> force.vector().normalized().cross(point.sub(BASE)).normalized().scale(strength);
        };
    }

    /**
     * The path cut where it reaches {@code fraction} of its length, ending exactly at that point.
     *
     * @param path     Points along the branch.
     * @param fraction Share of the length to keep, from 0 to 1.
     */
    private static List<Vector3d> cutAtFraction(List<Vector3d> path, double fraction) {
        double total = 0;
        for (int i = 1; i < path.size(); i++) {
            total += path.get(i).sub(path.get(i - 1)).length();
        }
        double target = total * fraction;
        List<Vector3d> result = new ArrayList<>();
        result.add(path.get(0));
        double walked = 0;
        for (int i = 1; i < path.size(); i++) {
            double piece = path.get(i).sub(path.get(i - 1)).length();
            if (walked + piece >= target) {
                if (piece > 0) {
                    result.add(path.get(i - 1).lerp(path.get(i), (target - walked) / piece));
                }
                return result;
            }
            result.add(path.get(i));
            walked += piece;
        }
        return result;
    }

    /**
     * Noise with small values removed on each axis, so only the larger wobbles bend the branch.
     *
     * @param value     Noise to clean up.
     * @param threshold Size below which a value is removed.
     */
    private static Vector3d thresholded(Vector3d value, double threshold) {
        return new Vector3d(soft(value.x(), threshold), soft(value.y(), threshold), soft(value.z(), threshold));
    }

    /**
     * 0 inside the threshold; beyond it, the excess rescaled so the full range still reaches 1.
     *
     * @param value     Value from -1 to 1.
     * @param threshold Size below which the value becomes 0.
     */
    private static double soft(double value, double threshold) {
        double magnitude = Math.abs(value);
        if (magnitude <= threshold || threshold >= 1) {
            return 0;
        }
        return Math.signum(value) * (magnitude - threshold) / (1 - threshold);
    }

    /**
     * Rotates a vector around a unit axis (Rodrigues' formula).
     *
     * @param vector  Vector to rotate.
     * @param axis    Unit axis.
     * @param radians Angle to turn.
     */
    private static Vector3d rotate(Vector3d vector, Vector3d axis, double radians) {
        if (radians == 0) {
            return vector;
        }
        double cosine = StrictMath.cos(radians);
        double sine = StrictMath.sin(radians);
        return vector.scale(cosine)
                .add(axis.cross(vector).scale(sine))
                .add(axis.scale(axis.dot(vector) * (1 - cosine)));
    }

    /**
     * Smoothstep from 0 to 1, clamped outside that range.
     *
     * @param value Input value.
     */
    private static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /**
     * Puts a trunk base on sloped ground, starting slightly under it along its lean so no edge floats.
     *
     * One of several trunks moves in toward the others until it stands on ground near their own.
     *
     * @param offset From the tree's center to the trunk.
     */
    private Vector3d onGround(Vector3d offset) {
        GroundPlane ground = preset.tree().ground();
        Vector3d base = BASE.add(offset);
        double height = ground.heightAt(base.x(), base.z());
        for (double share = 1; share >= 0 && !offset.equals(Vector3d.ZERO); share -= 0.25) {
            base = BASE.add(offset.scale(share));
            height = ground.heightAt(base.x(), base.z());
            double real = groundAt(base.x(), base.z());
            if (Math.abs(real - height) <= STEM_STEP) {
                height = Math.abs(real - height) < 1 ? height : real;
                break;
            }
        }
        Vector3d surface = base.add(new Vector3d(0, height, 0));
        if (ground.flat()) {
            return surface;
        }
        Vector3d lean = preset.tree().slopeRecovery() > 0 ? ground.normal().normalized() : Vector3d.UP;
        double sunk = baseRadius() * ground.steepness();
        Vector3d start = surface.sub(lean.scale(sunk));
        // On a ridge the ground can end before that; straight down there is always some.
        return start.y() < groundAt(start.x(), start.z()) ? start : surface.sub(Vector3d.UP.scale(sunk));
    }

    /**
     * Moves a trunk out from the tree's center, in the direction it leans, when the tree has several.
     */
    private Vector3d trunkOffset() {
        double spread = preset.tree().trunkSpread() * scale;
        if (spread <= 0 || request.rootCount() < 2) {
            return Vector3d.ZERO;
        }
        double roll = StrictMath.toRadians(request.placement().rollDeg()
                + bind(level.orientation().startRoll(), "orientation.startRoll").at(parentT));
        Vector3d normal = parentFrame.normal();
        Vector3d binormal = parentFrame.tangent().cross(normal).normalized();
        Vector3d radial = normal.scale(StrictMath.cos(roll)).add(binormal.scale(StrictMath.sin(roll)));
        double reach = 0.6 + 0.8 * TreeRandom.forPath(request.seed(), request.pathId() + "#trunk-spread").nextDouble();
        return radial.scale(spread * reach);
    }

    /**
     * Runs every stage for this branch.
     */
    private Optional<List<Node>> run() {
        double baseRadius = baseRadius();
        if (!Double.isFinite(baseRadius) || baseRadius > GenerationBudget.WORLD_LIMIT) {
            throw invalid("radius is too large");
        }
        orient();
        // Sink starts the branch a little inside its parent, so the joint has no gap.
        Vector3d start = attach.sub(startDirection.scale(request.placement().sink() * scale));
        double length = fitToEnvelope(withGrowth(resolveLength(baseRadius), baseRadius), start);
        if (shy && request.parent() != null && request.parent().branch().level() == 0) {
            raiseForRoom(length, start);
        }
        if (length <= 0) {
            return Optional.empty();
        }
        // Split the length into equal steps about one segment length each.
        request.budget().charge(length / (level.segmentLength() * scale));
        int segments = Math.max(1, (int) Math.min(MAX_NODES + 1.0, Math.ceil(length / (level.segmentLength() * scale))));
        if (segments > MAX_NODES) {
            throw new GenerationLimitException("tree exceeds the limit of " + MAX_NODES + " spine nodes");
        }
        double step = length / segments;
        Vector3d[] points = grow(start, segments, step);
        points = deform(points, step);
        for (Vector3d point : points) {
            if (!finite(point)) {
                throw invalid("settings produced invalid positions");
            }
        }
        List<Vector3d> limited = applyLimits(points);
        if (limited.size() < 2) {
            return Optional.empty();
        }
        for (Vector3d point : limited) {
            if (Math.abs(point.x()) > GenerationBudget.WORLD_LIMIT || Math.abs(point.y()) > GenerationBudget.WORLD_LIMIT
                    || Math.abs(point.z()) > GenerationBudget.WORLD_LIMIT) {
                throw invalid("branch extends more than " + (int) GenerationBudget.WORLD_LIMIT + " blocks from the origin");
            }
        }
        List<Node> nodes = applyRadius(limited, baseRadius, length);
        if (removed(limited, baseRadius, length)) {
            return Optional.empty();
        }
        return Optional.of(List.copyOf(nodes));
    }

    /**
     * An error naming this branch's level.
     *
     * @param problem What is wrong.
     */
    private GenerationLimitException invalid(String problem) {
        return new GenerationLimitException("level '" + level.name() + "': " + problem);
    }

    /**
     * One of this level's settings with its variation rolled for this branch.
     *
     * @param param   The setting.
     * @param setting Setting path within the level, such as {@code radius.base}.
     */
    private BoundParam bind(Param param, String setting) {
        return request.resolver().bind(param, "levels." + level.name() + "." + setting, request.pathId());
    }

    /**
     * Whether this level, or any level it grows from, is set to ignore the crown shape.
     */
    private boolean exemptFromEnvelope() {
        LevelPreset current = level;
        while (current != null) {
            if (current.length().stopShapeControl()) {
                return true;
            }
            String parentName = current.parent();
            current = parentName == null ? null : preset.levels().stream()
                    .filter(candidate -> candidate.name().equals(parentName))
                    .findFirst().orElseThrow(); // the loader only accepts parents that name an earlier level
        }
        return false;
    }

    /**
     * The radius where the branch starts: an absolute size plus a share of the parent's radius there, clamped to the
     * level's range and, when asked, to the parent.
     */
    private double baseRadius() {
        RadiusSettings settings = level.radius();
        double radius = Math.max(0, bind(settings.absolute(), "radius.absolute").at(parentT)) * scale;
        double parentRadius = request.parent() == null ? 0 : request.parent().radius(attachT);
        radius += Math.max(0, bind(settings.percentOfParent(), "radius.percentOfParent").at(parentT)) * parentRadius;
        radius = Math.clamp(radius, settings.min() * scale, settings.max() * scale);
        if (request.parent() != null && settings.clampToParent()) {
            radius = Math.min(radius, parentRadius);
        }
        return radius;
    }

    /**
     * The planned length: an absolute length plus shares of the parent's length and of this branch's radius, clamped
     * to the level's range. Zero means the branch is not grown.
     *
     * @param baseRadius This branch's radius at its base.
     */
    private double resolveLength(double baseRadius) {
        LengthSettings settings = level.length();
        double parentLength = request.parent() == null ? 0 : request.parent().naturalLength();
        double value = Math.max(0, bind(settings.absolute(), "length.absolute").at(parentT)) * scale
                + Math.max(0, bind(settings.percentOfParent(), "length.percentOfParent").at(parentT)) * parentLength
                + Math.max(0, bind(settings.percentOfRadius(), "length.percentOfRadius").at(parentT)) * baseRadius;
        if (value <= 0) {
            return 0;
        }
        return Math.clamp(value, settings.min() * scale, settings.max() * scale);
    }

    /**
     * The length with the extra growth the surroundings allow toward this branch's heading, so a crown reaches out to
     * fill room it has to itself. A branch on a trunk grows by the whole factor; a branch on another branch already
     * inherits its parent's growth through the share of the parent's length it takes, so only its own part grows.
     * Upright branches grow less, in proportion to how little they point sideways.
     *
     * @param length     Length as the preset sets it.
     * @param baseRadius Radius at the base.
     */
    private double withGrowth(double length, double baseRadius) {
        if (request.levelIndex() == 0 || request.around() == null || request.around().crownGrowth() == null
                || length <= 0) {
            return length;
        }
        double flat = Math.hypot(startDirection.x(), startDirection.z());
        if (flat < 1e-6) {
            return length;
        }
        double heading = StrictMath.toDegrees(StrictMath.atan2(startDirection.z(), startDirection.x()));
        double extra = (request.around().growth(heading) - 1) * flat;
        if (extra <= 0) {
            return length;
        }
        if (request.parent() == null || request.parent().branch().level() == 0) {
            return length * (1 + extra);
        }
        LengthSettings settings = level.length();
        double own = Math.max(0, bind(settings.absolute(), "length.absolute").at(parentT)) * scale
                + Math.max(0, bind(settings.percentOfRadius(), "length.percentOfRadius").at(parentT)) * baseRadius;
        return length + Math.min(own, length) * extra;
    }

    /**
     * Sets the starting heading. The branch leaves its parent at the start angle (0 along the parent, 0.5 straight
     * out), on the side picked by its roll. Alignment turns the parent's frame toward the sky first, and align turns
     * the chosen side toward the sky, so branches favor growing upward instead of down.
     */
    private void orient() {
        Vector3d tangent = parentFrame.tangent();
        // "Up" as seen from the parent: the sky direction with the part along the parent removed.
        Vector3d sky = Vector3d.UP.sub(tangent.scale(Vector3d.UP.dot(tangent))).normalized();
        Vector3d normal = parentFrame.normal();
        double alignment = level.orientation().alignment();
        if (alignment > 0 && !sky.equals(Vector3d.ZERO)) {
            Vector3d blended = normal.lerp(sky, alignment).normalized();
            normal = blended.equals(Vector3d.ZERO) ? sky : blended;
        }
        Vector3d binormal = tangent.cross(normal).normalized();
        double rollDeg = request.placement().rollDeg() + bind(level.orientation().startRoll(), "orientation.startRoll").at(parentT);
        double roll = StrictMath.toRadians(rollDeg);
        Vector3d radial = normal.scale(StrictMath.cos(roll)).add(binormal.scale(StrictMath.sin(roll)));
        double align = level.generation().align();
        if (align > 0 && !sky.equals(Vector3d.ZERO)) {
            Vector3d blended = radial.lerp(sky, align).normalized();
            radial = blended.equals(Vector3d.ZERO) ? sky : blended;
        }
        double angle = request.placement().extendsParent() ? 0
                : bind(level.orientation().startAngle(), "orientation.startAngle").at(parentT) * Math.PI;
        startDirection = tangent.scale(StrictMath.cos(angle)).add(radial.scale(StrictMath.sin(angle))).normalized();
        startRadial = radial;
        startSide = tangent.cross(radial).normalized();
        if (shy && request.parent() != null && request.parent().branch().level() == 0) {
            turnTowardRoom();
        }
    }

    /**
     * Crown shyness for a branch leaving the trunk: turns it once, at its base, by up to {@value #ROOM_TURN} degrees
     * about the vertical toward the heading nearby with the most room before the crown limit, so fewer branches start
     * straight at a neighbour and more fill the far corners of the tree's own ground. The branch then grows as it
     * would; nothing bends it later.
     */
    private void turnTowardRoom() {
        double flat = Math.hypot(startDirection.x(), startDirection.z());
        if (flat < 1e-6) {
            return;
        }
        double heading = StrictMath.toDegrees(StrictMath.atan2(startDirection.z(), startDirection.x()));
        double best = 0;
        double bestRoom = request.around().reach(request.stem(), heading);
        for (double turn = -ROOM_TURN; turn <= ROOM_TURN; turn += ROOM_STEP) {
            double room = request.around().reach(request.stem(), heading + turn);
            if (room > bestRoom + 1e-9) {
                best = turn;
                bestRoom = room;
            }
        }
        if (best == 0) {
            return;
        }
        // Headings turn from +x toward +z, which is a turn about -y.
        double radians = -StrictMath.toRadians(best);
        startDirection = rotate(startDirection, Vector3d.UP, radians).normalized();
        startRadial = rotate(startRadial, Vector3d.UP, radians);
        startSide = rotate(startSide, Vector3d.UP, radians);
    }

    /**
     * Crown shyness for a branch leaving the trunk with too little room ahead: starts it steeper, once, at its base, by
     * up to {@value #ROOM_RAISE} degrees, so its length runs up rather than out and fewer of its side branches are cut
     * off at the crown limit, as crowded trees grow narrow upright crowns. The branch then grows as it would.
     *
     * @param length Planned length.
     * @param start  Where the branch starts.
     */
    private void raiseForRoom(double length, Vector3d start) {
        double flat = Math.hypot(startDirection.x(), startDirection.z());
        if (flat < 1e-6 || length <= 0) {
            return;
        }
        Vector3d centred = shyCentred(start);
        double x = centred.x() - BASE.x();
        double z = centred.z() - BASE.z();
        double heading = StrictMath.toDegrees(StrictMath.atan2(startDirection.z(), startDirection.x()));
        double room = Math.max(0, request.around().reach(request.stem(), heading) - SHY_INSET - Math.hypot(x, z));
        if (length * flat <= room) {
            return;
        }
        double elevation = StrictMath.atan2(startDirection.y(), flat);
        double wanted = StrictMath.acos(Math.clamp(room / length, 0, 1));
        double raised = Math.min(wanted, Math.min(elevation + StrictMath.toRadians(ROOM_RAISE), MAX_ELEVATION));
        if (raised <= elevation) {
            return;
        }
        Vector3d out = new Vector3d(startDirection.x() / flat, 0, startDirection.z() / flat);
        Vector3d steeper = out.scale(StrictMath.cos(raised)).add(Vector3d.UP.scale(StrictMath.sin(raised)));
        Vector3d axis = startDirection.cross(steeper);
        if (axis.length() < 1e-9) {
            return;
        }
        axis = axis.normalized();
        double angle = raised - elevation;
        startDirection = steeper.normalized();
        startRadial = rotate(startRadial, axis, angle);
        startSide = rotate(startSide, axis, angle);
    }

    /**
     * With the "scale length" crown action, shortens the branch to the distance it can travel in a straight line
     * before leaving the envelope, times the level's shape scale. Other actions keep the length.
     *
     * @param length Planned length.
     * @param start  Where the branch starts.
     */
    private double fitToEnvelope(double length, Vector3d start) {
        if (!usesEnvelope || preset.shapeControl().action() != ShapeControl.Action.SCALE_LENGTH || length <= 0) {
            return length;
        }
        request.budget().charge(length / 0.1);
        double inside = 0;
        for (double distance = 0; distance <= length; distance += 0.1) {
            if (!insideEnvelope(start.add(startDirection.scale(distance)))) {
                break;
            }
            inside = distance;
        }
        return Math.min(length, inside * level.length().shapeScale());
    }

    /**
     * Whether a point lies inside this level's reach of the crown envelope, measured around the trunks' center line.
     *
     * @param point Point to check.
     */
    private boolean insideEnvelope(Vector3d point) {
        return envelope.contains(enveloped(point), request.treeHeight(), scale, level.length().crownReach());
    }

    /**
     * The point moved so the trunk at its height sits on the center line; unchanged while trunks are still growing.
     *
     * @param point Point to move.
     */
    private Vector3d centered(Vector3d point) {
        return request.axis() == null ? point : request.axis().recenter(point);
    }

    /**
     * The point as crown limits see it: moved so the stem this branch grows from sits on the center line when that stem
     * has limits of its own, as each stem of a clump keeps to its own ground; otherwise as {@link #centered}.
     *
     * @param point Point to move.
     */
    private Vector3d shyCentred(Vector3d point) {
        return request.stemAxis() != null && request.around().ownLimits(request.stem())
                ? request.stemAxis().recenter(point) : centered(point);
    }

    /**
     * The point as the crown envelope sees it: centred on the trunk, and where the surroundings let the crown grow out
     * to fill room of its own, drawn in toward the trunk so the envelope stretches that way (see
     * {@link Surroundings#envelopeView}). Elsewhere just centred.
     *
     * @param point Point to move.
     */
    private Vector3d enveloped(Vector3d point) {
        Vector3d centred = centered(point);
        return request.around() == null ? centred : request.around().envelopeView(centred);
    }

    /**
     * Walks the spine one step at a time. At each step the heading is nudged by early noise, gravity, the pull of the
     * parent, every force, the three curls and twist, then steered along the envelope; the next point is one step
     * along the new heading.
     *
     * @param start    Where the branch starts.
     * @param segments Number of steps.
     * @param step     Length of each step.
     */
    private Vector3d[] grow(Vector3d start, int segments, double step) {
        ShapeSettings shape = level.shape();
        NoiseSettings noise = level.noise();
        BoundParam gravity = bind(shape.gravity(), "shape.gravity");
        BoundParam ancestor = bind(shape.ancestor(), "shape.ancestor");
        BoundParam straightness = bind(shape.straightness(), "shape.straightness");
        BoundParam twist = bind(shape.twist(), "shape.twist");
        BoundParam curlUp = bind(shape.curlUp(), "shape.curlUp");
        BoundParam curlRight = bind(shape.curlRight(), "shape.curlRight");
        BoundParam curlOut = bind(shape.curlOut(), "shape.curlOut");
        BoundParam earlyAmount = bind(noise.earlyAmount(), "noise.earlyAmount");
        SmoothNoise earlyNoise = earlyAmount.value() == 0 ? null : new SmoothNoise(
                TreeRandom.forPath(request.seed(), request.pathId() + "#noise-early"),
                2 + (int) Math.round(noise.earlyTurbulence() * segments));
        List<BoundForce> forces = new ArrayList<>(preset.forceList().size());
        for (ForceSettings force : preset.forceList()) {
            Param response = level.forces().getOrDefault(force.name(), FULL_RESPONSE);
            forces.add(new BoundForce(force, bind(response, "forces." + force.name()), windHeading(force),
                    gustNoise(force)));
        }
        // Thick branches resist wind: 1 for a radius of one block or more.
        double thickness = Math.min(1, baseRadius() / scale);

        Vector3d[] points = new Vector3d[segments + 1];
        points[0] = start;
        Vector3d direction = startDirection;
        for (int i = 0; i < segments; i++) {
            double s = i / (double) segments;
            Vector3d point = points[i];
            Vector3d heading = direction;
            // Bending settings are per block at unit scale, so segment length does not change the shape.
            double blocks = step / scale;
            if (earlyNoise != null) {
                // Straightness quiets the noise near the base, fading out toward the tip.
                double amount = earlyAmount.at(s) * (1 - straightness.at(s) * (1 - s)) * blocks;
                heading = heading.add(thresholded(earlyNoise.at(s), noise.earlyThreshold()).scale(amount));
            }
            heading = heading.add(Vector3d.UP.scale(-gravity.at(s) * blocks));
            heading = applyAncestor(heading, point, ancestor.at(s) * blocks);
            for (BoundForce force : forces) {
                Vector3d push = force.force().type() == ForceSettings.Type.WIND
                        ? windAt(force, point, thickness) : forceAt(force.force(), point);
                heading = heading.add(push.scale(force.response().at(s) * blocks));
            }
            // Curls are in degrees per block, toward the parent's direction, the side, and away from the parent.
            double perStep = StrictMath.toRadians(1) * blocks;
            heading = heading
                    .add(parentFrame.tangent().scale(curlUp.at(s) * perStep))
                    .add(startSide.scale(curlRight.at(s) * perStep))
                    .add(startRadial.scale(curlOut.at(s) * perStep));
            heading = rotate(heading, startDirection, StrictMath.toRadians(twist.at(s) * blocks));
            heading = applySteer(heading, point);
            heading = applyGround(heading, point);
            if (!finite(heading) || !Double.isFinite(heading.length())) {
                throw invalid("bending settings are too large");
            }
            // If the pushes cancel out exactly, keep going the same way.
            Vector3d next = heading.normalized();
            direction = next.equals(Vector3d.ZERO) ? direction : next;
            points[i + 1] = point.add(slopeBent(direction, (i + 0.5) / segments).scale(step));
        }
        return points;
    }

    /**
     * Tilts a trunk's growth toward the ground normal near its base, fading out with height. Only the drawn step is
     * tilted, so sun, wind and noise keep acting on the upright heading the trunk recovers to.
     *
     * @param direction Growth direction.
     * @param s         Fraction of the way along the branch.
     */
    private Vector3d slopeBent(Vector3d direction, double s) {
        double recovery = preset.tree().slopeRecovery();
        if (request.parent() != null || preset.tree().ground().flat() || recovery <= 0) {
            return direction;
        }
        Vector3d normal = preset.tree().ground().normal().normalized();
        double angle = StrictMath.acos(Math.clamp(normal.y(), -1, 1)) * (1 - smooth(s / recovery));
        return rotate(direction, Vector3d.UP.cross(normal).normalized(), angle);
    }

    /**
     * Bends toward or away from the parent. A heading directly opposed turns along the parent to bend.
     *
     * @param heading Current growth direction.
     * @param point   Current point.
     * @param amount  How strongly to bend: positive toward the parent, negative away.
     */
    private Vector3d applyAncestor(Vector3d heading, Vector3d point, double amount) {
        if (request.parent() == null || amount == 0) {
            return heading;
        }
        // The direction back to the parent's center line, ignoring how far along the parent the point is.
        Vector3d offset = point.sub(attach);
        Vector3d toParent = offset.sub(parentFrame.tangent().scale(offset.dot(parentFrame.tangent()))).normalized().scale(-1);
        Vector3d pull = toParent.scale(amount);
        double opposing = Math.max(0, -heading.normalized().dot(pull.normalized()));
        return heading.add(pull).add(parentFrame.tangent().scale(Math.abs(amount) * opposing));
    }

    /**
     * The wind's heading for this tree. Every branch shares it, so the whole tree leans one way.
     *
     * @param force A wind force.
     */
    private Vector3d windHeading(ForceSettings force) {
        return force.type() != ForceSettings.Type.WIND ? null : windHeading(force, request.seed());
    }

    /**
     * One gust pattern per tree and force, so neighboring branches feel the same gust.
     *
     * @param force A wind force.
     */
    private ValueNoise3 gustNoise(ForceSettings force) {
        if (force.type() != ForceSettings.Type.WIND) {
            return null;
        }
        return new ValueNoise3(Double.doubleToRawLongBits(
                TreeRandom.forPath(request.seed(), "force/" + force.name() + "/gust").nextDouble()));
    }

    /**
     * Wind grows with height, varies with gusts, and bends a branch more the thinner it is.
     *
     * @param bound     The wind and this branch's response to it.
     * @param point     Current point.
     * @param thickness Branch radius here.
     */
    private Vector3d windAt(BoundForce bound, Vector3d point, double thickness) {
        ForceSettings force = bound.force();
        ForceSettings.Wind wind = force.wind();
        double strength = force.strength() / (1 + force.falloff() * point.sub(BASE).length());
        // 0 at the ground and 1 at the treetop, raised to the height power so the top sways most.
        double height = request.treeHeight() <= 0 ? 1 : Math.clamp(point.y() / request.treeHeight(), 0, 1);
        double size = wind.gustSize() * scale;
        double gust = 1 + wind.gust() * (2 * bound.gusts().at(point.x() / size, point.y() / size, point.z() / size) - 1);
        double flex = 1 + wind.flexibility() * (1 - thickness);
        return bound.heading().scale(strength * StrictMath.pow(height, wind.heightPower()) * gust * flex);
    }

    /**
     * Near the boundary, turns outward growth along the crown surface instead.
     *
     * @param heading Current growth direction.
     * @param point   Current point.
     */
    private Vector3d applySteer(Vector3d heading, Vector3d point) {
        double steer = preset.shapeControl().steer();
        if (!usesEnvelope || steer <= 0) {
            return heading;
        }
        double limit = envelope.edgeAt(enveloped(point), request.treeHeight(), scale) * level.length().crownReach();
        if (limit <= 0) {
            return heading;
        }
        Vector3d relative = enveloped(point);
        double proximity = CrownEnvelope.radialDistance(relative) / limit;
        if (proximity <= STEER_START) {
            return heading;
        }
        Vector3d outward = new Vector3d(relative.x() - BASE.x(), 0, relative.z() - BASE.z()).normalized();
        double outwardSpeed = heading.dot(outward);
        if (outwardSpeed <= 0) {
            return heading;
        }
        // Grows from 0 where steering starts to full strength at the envelope. The outward part of the heading is
        // moved, in proportion, into the direction along the surface.
        double strength = Math.min(1, steer * (proximity - STEER_START) / (1 - STEER_START));
        Vector3d along = heading.sub(outward.scale(outwardSpeed));
        along = along.length() < 1e-6 ? Vector3d.UP : along.normalized();
        return heading.sub(outward.scale(outwardSpeed * strength)).add(along.scale(outwardSpeed * strength));
    }

    /**
     * Where the ground rises steeply ahead, turns growth along it instead of into it, so a tree on a hillside keeps
     * its whole crown. Level ground turns nothing: what hangs down to it ends there.
     *
     * @param heading Current growth direction.
     * @param point   Current point.
     */
    private Vector3d applyGround(Vector3d heading, Vector3d point) {
        Vector3d away = Vector3d.ZERO;
        int solid = 0;
        int felt = 0;
        for (double x = -GROUND_FEEL; x <= GROUND_FEEL; x += GROUND_FEEL / 2) {
            for (double z = -GROUND_FEEL; z <= GROUND_FEEL; z += GROUND_FEEL / 2) {
                double surface = groundAt(point.x() + x, point.z() + z);
                for (double y = -GROUND_FEEL; y <= GROUND_FEEL; y += GROUND_FEEL / 2) {
                    Vector3d offset = new Vector3d(x, y, z);
                    if (offset.length() > GROUND_FEEL) {
                        continue;
                    }
                    felt++;
                    if (point.y() + y < surface) {
                        solid++;
                        away = away.sub(offset);
                    }
                }
            }
        }
        if (solid == 0 || solid == felt) {
            return heading;
        }
        Vector3d normal = away.normalized();
        double into = -heading.dot(normal);
        if (request.parent() != null && point.y() < groundAt(point.x(), point.z())) {
            into = Math.max(0, into) + 0.5;
        }
        if (into <= 0) {
            return heading;
        }
        // Full strength about a block off the ground, on slopes of 30 degrees and more.
        double strength = Math.min(1, 3.0 * solid / felt) * Math.min(1, 2 * Math.hypot(normal.x(), normal.z()));
        Vector3d along = heading.add(normal.scale(into));
        along = along.length() < 1e-6 ? Vector3d.UP.sub(normal.scale(normal.y())) : along;
        return heading.add(normal.scale(into * strength)).add(along.normalized().scale(into * strength));
    }

    /**
     * The height of the ground at a point: the real ground where it is known, otherwise the slope the tree stands on.
     */
    private double groundAt(double x, double z) {
        Surroundings.Terrain terrain = request.around() == null ? null : request.around().terrain();
        return terrain == null ? preset.tree().ground().heightAt(x, z)
                : terrain.openAt((int) Math.floor(x), (int) Math.floor(z));
    }

    /**
     * How far from the trunk a branch may grow toward a horizontal offset: a little inside the crown limit there,
         * leaving room for its leaves.
         *
         * @param x Offset along x from the trunk at the same height.
         * @param z Offset along z from the trunk at the same height.
         */
    private double stopAt(double x, double z) {
        double degrees = StrictMath.toDegrees(StrictMath.atan2(z, x));
        return Math.max(0.5, request.around().reach(request.stem(), degrees) - SHY_INSET);
    }

    /**
     * How far a point lies past this branch's stopping point toward its heading, negative inside it. Measured from the
     * trunk at the point's height, so a trunk bent by wind carries its crown limits with it.
     *
     * @param point Point to check.
     */
    private double pastLimit(Vector3d point) {
        Vector3d relative = shyCentred(point);
        double x = relative.x() - BASE.x();
        double z = relative.z() - BASE.z();
        return Math.hypot(x, z) - stopAt(x, z);
    }

    /**
     * Offsets the grown points sideways without changing the heading that produced them: a repeating wave (path), a
     * sawtooth zigzag, and late noise. The base point never moves, so the branch stays attached.
     *
     * @param points Grown points; changed in place.
     * @param step   Length of each step.
     */
    private Vector3d[] deform(Vector3d[] points, double step) {
        ShapeSettings shape = level.shape();
        NoiseSettings noise = level.noise();
        PathSettings pathSettings = level.path();
        BoundParam pathAmount = bind(pathSettings.amount(), "path.amount");
        BoundParam pathOffset = bind(pathSettings.offset(), "path.offset");
        BoundParam zigzag = bind(shape.zigzag(), "shape.zigzag");
        BoundParam zigzagLength = bind(shape.zigzagLength(), "shape.zigzagLength");
        BoundParam lateAmount = bind(noise.lateAmount(), "noise.lateAmount");
        BoundParam straightness = bind(shape.straightness(), "shape.straightness");
        int segments = points.length - 1;
        SmoothNoise lateNoise = lateAmount.value() == 0 ? null : new SmoothNoise(
                TreeRandom.forPath(request.seed(), request.pathId() + "#noise-late"),
                2 + (int) Math.round(noise.lateTurbulence() * segments * (1 - noise.lateSmooth())));
        double tile = pathSettings.length() * scale;
        List<Frame> frames = Frame.parallelTransport(Arrays.asList(points), parentFrame.normal());

        Vector3d[] deformed = new Vector3d[points.length];
        deformed[0] = points[0];
        for (int i = 1; i < points.length; i++) {
            double s = i / (double) segments;
            double arc = i * step;
            Frame frame = frames.get(i);
            Vector3d offset = Vector3d.ZERO;
            if (pathAmount.value() != 0) {
                // A sine wave one tile long, whose side turns by the path twist per tile and which eases in over the first
                // quarter tile.
                double rotation = StrictMath.toRadians(pathSettings.twist()) * arc / tile;
                Vector3d lateral = frame.normal().scale(StrictMath.cos(rotation)).add(frame.binormal().scale(StrictMath.sin(rotation)));
                double phase = 2 * Math.PI * (arc / tile + pathOffset.at(s));
                offset = offset.add(lateral.scale(StrictMath.sin(phase) * pathAmount.at(s) * scale
                        * smooth(arc / (tile * 0.25))));
            }
            double zigAngle = zigzag.at(s);
            if (zigAngle != 0) {
                // A triangle wave whose slope gives the zigzag angle.
                double zigLength = Math.max(0.25, zigzagLength.at(s)) * scale;
                double phase = (arc / zigLength) % 2;
                double triangle = phase <= 1 ? phase : 2 - phase;
                offset = offset.add(frame.binormal().scale(triangle * zigLength * StrictMath.tan(StrictMath.toRadians(zigAngle))));
            }
            if (lateNoise != null) {
                // Faded in over the first 15% so the base stays where it attaches.
                double amount = lateAmount.at(s) * (1 - straightness.at(s) * (1 - s)) * smooth(s / 0.15) * scale;
                offset = offset.add(lateNoise.at(s).scale(amount));
            }
            deformed[i] = points[i].add(offset);
        }
        return applyJink(deformed);
    }

    /**
     * Makes the branch angular: it is split into a few pieces and each piece is pulled toward a straight line between
     * its ends, so the bends gather at the joints. Uniformity controls how evenly the joints are spaced.
     *
     * @param points Points of the branch; changed in place.
     */
    private Vector3d[] applyJink(Vector3d[] points) {
        JinkSettings jink = level.jink();
        if (jink.amount() <= 0) {
            return points;
        }
        int segments = points.length - 1;
        int pieces = Math.max(1, Math.min(segments, (int) Math.round(bind(jink.segments(), "jink.segments").at(0.5))));
        TreeRandom random = TreeRandom.forPath(request.seed(), request.pathId() + "#jink");
        int[] breaks = new int[pieces + 1];
        breaks[pieces] = segments;
        // Joint positions: evenly spaced, jittered, and kept in order with at least one segment between them.
        for (int j = 1; j < pieces; j++) {
            double jitter = random.range(-0.5, 0.5) * (1 - jink.uniformity());
            int index = (int) Math.round((j + jitter) * segments / pieces);
            breaks[j] = Math.max(breaks[j - 1] + 1, Math.min(segments - (pieces - j), index));
        }
        Vector3d[] jinked = points.clone();
        for (int j = 0; j < pieces; j++) {
            Vector3d from = points[breaks[j]];
            Vector3d to = points[breaks[j + 1]];
            int span = breaks[j + 1] - breaks[j];
            for (int i = breaks[j]; i <= breaks[j + 1]; i++) {
                Vector3d straight = from.lerp(to, (i - breaks[j]) / (double) span);
                jinked[i] = points[i].lerp(straight, jink.amount());
            }
        }
        return jinked;
    }

    /**
     * Shortens the spine: a random break, then the tree's height limit, the crown envelope, and in a forest where it
     * would reach past a crown limit or into the gap kept from neighbouring blocks.
     *
     * @param points Points of the branch.
     */
    private List<Vector3d> applyLimits(Vector3d[] points) {
        List<Vector3d> path = new ArrayList<>(Arrays.asList(points));
        BreakSettings breakage = level.breakage();
        if (breakage.chance() > 0
                && TreeRandom.forPath(request.seed(), request.pathId() + "#break").chance(breakage.chance())) {
            path = cutAtFraction(path, Math.clamp(bind(breakage.spot(), "break.spot").at(parentT), 0.05, 1));
        }
        path = cutAtHeight(path);
        if (usesEnvelope) {
            path = cutWhere(path, this::insideEnvelope);
        }
        if (shy || neighbours != null) {
            List<Vector3d> uncut = path;
            if (shy) {
                path = cutWhere(path, point -> pastLimit(point) <= 0);
            }
            if (neighbours != null) {
                path = cutAtIntrusion(path);
            }
            if (path.size() >= 2 && !path.equals(uncut)) {
                naturalLength = 0;
                for (int i = 1; i < uncut.size(); i++) {
                    naturalLength += uncut.get(i).sub(uncut.get(i - 1)).length();
                }
            }
        }
        return path;
    }

    /**
     * The path up to where it first rises past the maximum height, ending exactly at that height. Empty when it
     * starts above it.
     *
     * @param path Points along the branch.
     */
    private List<Vector3d> cutAtHeight(List<Vector3d> path) {
        double maximum = preset.tree().maxHeight();
        if (path.get(0).y() > maximum) {
            return List.of();
        }
        List<Vector3d> result = new ArrayList<>();
        result.add(path.get(0));
        for (int i = 1; i < path.size(); i++) {
            Vector3d point = path.get(i);
            if (point.y() > maximum) {
                Vector3d previous = path.get(i - 1);
                result.add(previous.lerp(point, (maximum - previous.y()) / (point.y() - previous.y())));
                return result;
            }
            result.add(point);
        }
        return result;
    }

    /**
     * The path up to where it first leaves a region, such as the envelope. The exit point is found by halving the last
     * segment 24 times, which pins it to well under a millionth of a block. Empty when the branch starts outside.
     *
     * @param path   Points along the branch.
     * @param region Whether a point is inside the region.
     */
    private List<Vector3d> cutWhere(List<Vector3d> path, Predicate<Vector3d> region) {
        if (path.isEmpty() || !region.test(path.get(0))) {
            return List.of();
        }
        List<Vector3d> result = new ArrayList<>();
        result.add(path.get(0));
        for (int i = 1; i < path.size(); i++) {
            Vector3d point = path.get(i);
            if (region.test(point)) {
                result.add(point);
                continue;
            }
            Vector3d inside = path.get(i - 1);
            Vector3d outside = point;
            for (int iteration = 0; iteration < 24; iteration++) {
                Vector3d middle = inside.lerp(outside, 0.5);
                if (region.test(middle)) {
                    inside = middle;
                } else {
                    outside = middle;
                }
            }
            result.add(inside);
            return result;
        }
        return result;
    }

    /**
     * The path up to where it has grown too far within the gap around neighbouring blocks: a fully shy branch stops
     * before the gap, a half shy one after {@value #INTRUSION} blocks inside it. Empty when a fully shy branch
     * starts inside the gap.
     *
     * @param path Points along the branch.
     */
    private List<Vector3d> cutAtIntrusion(List<Vector3d> path) {
        double shyness = Math.clamp(request.around().shyness(), 1e-6, 1);
        double allowed = INTRUSION * (1 - shyness) / shyness;
        double inside = 0;
        for (int i = 0; i < path.size(); i++) {
            Vector3d point = path.get(i);
            if (request.around().near(point.x(), point.y(), point.z())) {
                inside += i == 0 ? 0 : point.sub(path.get(i - 1)).length();
                if (inside >= allowed) {
                    return path.subList(0, i);
                }
            }
        }
        return path;
    }

    /**
     * Gives every point a radius from the taper curve, measured against the planned length so a branch cut short
     * keeps a thick end rather than re-tapering. Length compensation pulls the radius back toward the base radius.
     *
     * @param path          Points along the branch.
     * @param baseRadius    Radius at the base.
     * @param plannedLength Length before any cuts.
     */
    private List<Node> applyRadius(List<Vector3d> path, double baseRadius, double plannedLength) {
        RadiusSettings settings = level.radius();
        List<Node> nodes = new ArrayList<>(path.size());
        double arc = 0;
        for (int i = 0; i < path.size(); i++) {
            if (i > 0) {
                arc += path.get(i).sub(path.get(i - 1)).length();
            }
            double s = Math.min(1, arc / plannedLength);
            double radius = baseRadius * settings.taper().eval(s);
            radius += (baseRadius - radius) * settings.lengthCompensation() * s;
            nodes.add(new Node(path.get(i), Math.clamp(radius, settings.min() * scale, settings.max() * scale)));
        }
        return nodes;
    }

    /**
     * Whether pruning removes the whole branch: at random; more often the more it points up or down; more often the
     * more it points back in toward the trunk; when it dips under the ground; or when it is too long for its radius.
     *
     * @param path       Points along the branch.
     * @param baseRadius Radius at the base.
     * @param length     Planned length.
     */
    private boolean removed(List<Vector3d> path, double baseRadius, double length) {
        PruneSettings prune = level.prune();
        // Every roll is drawn even when unused, so changing one prune setting never reshuffles the others.
        TreeRandom random = TreeRandom.forPath(request.seed(), request.pathId() + "#prune");
        double generalRoll = random.nextDouble();
        double upRoll = random.nextDouble();
        double downRoll = random.nextDouble();
        double interiorRoll = random.nextDouble();
        double groundRoll = random.nextDouble();
        Vector3d start = path.get(0);
        Vector3d direction = path.get(path.size() - 1).sub(start).normalized();
        if (generalRoll < prune.general()
                || upRoll < prune.up() * Math.max(0, direction.y())
                || downRoll < prune.down() * Math.max(0, -direction.y())) {
            return true;
        }
        Vector3d outward = new Vector3d(start.x() - BASE.x(), 0, start.z() - BASE.z()).normalized();
        if (interiorRoll < prune.interior() * Math.max(0, -direction.dot(outward))) {
            return true;
        }
        GroundPlane ground = preset.tree().ground();
        // A trunk on a slope or on real ground may start under it on purpose.
        boolean buriedBase = request.parent() == null
                && (!ground.flat() || request.around() != null && request.around().terrain() != null);
        if (prune.ground() > 0 && groundRoll < prune.ground() && !buriedBase
                && path.stream().anyMatch(point -> point.y() < groundAt(point.x(), point.z()))) {
            return true;
        }
        double killRatio = level.radius().lengthKillRatio();
        return killRatio > 0 && (baseRadius <= 0 || length / baseRadius > killRatio);
    }

    /**
     * A grown branch.
     *
     * @param nodes         Its nodes.
     * @param naturalLength Its length before crown shyness cut it short, or NaN when it was not cut.
     */
    public record Built(List<Node> nodes, double naturalLength) {
    }

    /**
     * Everything needed to grow one branch. A null parent means a root stem.
     *
     * @param preset     Species being generated.
     * @param levelIndex Index of this branch's level in the preset.
     * @param parent     Sampler of the parent branch, or null for a trunk.
     * @param placement  Where this branch starts on its parent.
     * @param treeHeight Height used to measure the crown.
     * @param pathId     Unique path of this branch.
     * @param resolver   Applies this seed's random variance to parameters.
     * @param budget     Work limit that stops runaway presets and allows cancelling.
     * @param axis       Center line of the trunks, used by the crown shape; null while trunks are built.
     * @param rootCount  Number of trunks on this tree.
     * @param around     The tree's surroundings in a forest, whose crown limits bend and stop branches; null alone.
     * @param stem       Index of the stem this branch grows from, in the order the stems grow; -1 for a stem itself.
     * @param stemAxis   Center line of that stem alone; null for a stem itself.
     */
    public record SpineRequest(SpeciesPreset preset, int levelIndex, @Nullable BranchSampler parent,
                               Placement placement,
                               double treeHeight, String pathId, ParamResolver resolver, long seed,
                               GenerationBudget budget, @Nullable TrunkAxis axis, int rootCount,
                               @Nullable Surroundings around,
                               int stem, @Nullable TrunkAxis stemAxis) {
    }

    /**
     * A force with this branch's response.
     *
     * @param force    The force settings.
     * @param response This branch's multiplier on the force.
     * @param heading  This tree's wind direction, or null for other force types.
     * @param gusts    This tree's gust pattern, or null for other force types.
     */
    private record BoundForce(ForceSettings force, BoundParam response, Vector3d heading, ValueNoise3 gusts) {
    }

    /**
     * Smooth 3D noise along a branch, in the range -1 to 1.
     *
     * @param knots Random x, y, z values at evenly spaced knots along the branch.
     */
    private record SmoothNoise(double[] knots, int count) {
        /**
         * @param random Random source for the knots.
         * @param count  Number of knots; more knots give a busier, more turbulent wobble.
         */
        SmoothNoise(TreeRandom random, int count) {
            this(new double[Math.max(2, count) * 3], Math.max(2, count));
            for (int i = 0; i < knots.length; i++) {
                knots[i] = random.range(-1, 1);
            }
        }

        /**
         * The noise at fraction {@code s} along the branch, eased between the two nearest knots.
         *
         * @param s Fraction of the way along the branch, from 0 to 1.
         */
        Vector3d at(double s) {
            double position = Math.clamp(s, 0, 1) * (count - 1);
            int lower = Math.min(count - 2, (int) position);
            double blend = smooth(position - lower);
            return new Vector3d(component(lower, 0, blend), component(lower, 1, blend), component(lower, 2, blend));
        }

        /**
         * One axis of the noise between knot {@code lower} and the next.
         *
         * @param lower Index of the knot before the point.
         * @param axis  0 for x, 1 for y, 2 for z.
         * @param blend How far toward the next knot, from 0 to 1.
         */
        private double component(int lower, int axis, double blend) {
            double a = knots[lower * 3 + axis];
            return a + (knots[(lower + 1) * 3 + axis] - a) * blend;
        }
    }
}
