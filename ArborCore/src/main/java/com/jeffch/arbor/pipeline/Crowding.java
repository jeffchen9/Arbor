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

package com.jeffch.arbor.pipeline;

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.Surroundings;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.Node;
import com.jeffch.arbor.skeleton.Skeleton;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How shade changes a tree in a forest after its branches grow: shaded twigs die back and leaves thin out where the
 * light is low. Crown shyness acts only while the branches grow (see the skeleton's spine builder); the leaves follow
 * the branches, kept only out of neighboring blocks.
 */
final class Crowding {
    /**
     * Light below which shade takes its full toll on the leaves.
     */
    private static final double DARK = 0.15;
    /**
     * Light above which leaves grow as in the open.
     */
    private static final double BRIGHT = 0.6;
    /**
     * A twig dies when the light at its tip is below this times the shade strength.
     */
    private static final double DIEBACK = 0.4;
    /**
     * The fewest branches above the trunk that dieback leaves, unless the tree had fewer.
     */
    private static final int MIN_BRANCHES = 4;

    private Crowding() {
    }

    /**
     * The skeleton without the twigs its surroundings kill: branches above the trunk that carry no branches of their own
     * and whose tip is too dark. It repeats, so a branch whose twigs all died can die in turn. Trunks always stay, and
     * so do at least a tenth of the other branches (at least {@value #MIN_BRANCHES}).
     *
     * @param skeleton The grown skeleton.
     * @param around   The tree's surroundings.
     */
    static Skeleton dieBack(Skeleton skeleton, Surroundings around) {
        if (skeleton.branches().isEmpty() || around.shade() <= 0 || around.light() == null) {
            return skeleton;
        }
        List<Branch> kept = skeleton.branches();
        long others = kept.stream().filter(branch -> branch.level() > 0).count();
        long remaining = others;
        long minimum = Math.min(others, Math.max(MIN_BRANCHES, others / 10));
        boolean changed = true;
        while (changed) {
            changed = false;
            Set<String> parents = new HashSet<>();
            for (Branch branch : kept) {
                if (branch.parentPathId() != null) {
                    parents.add(branch.parentPathId());
                }
            }
            List<Branch> next = new ArrayList<>(kept.size());
            for (Branch branch : kept) {
                if (branch.level() > 0 && remaining > minimum && !parents.contains(branch.pathId())
                        && dies(branch, around)) {
                    remaining--;
                    changed = true;
                } else {
                    next.add(branch);
                }
            }
            kept = next;
        }
        return kept.size() == skeleton.branches().size() ? skeleton : new Skeleton(skeleton.treeHeight(), List.copyOf(kept));
    }

    /**
     * Whether a branch with no branches of its own dies: its tip is in deep shade.
     *
     * @param branch Branch to check.
     * @param around The tree's surroundings.
     */
    private static boolean dies(Branch branch, Surroundings around) {
        List<Node> nodes = branch.nodes();
        Vector3d tip = nodes.getLast().position();
        return around.lightAt(tip) < DIEBACK * around.shade();
    }

    /**
     * The leaf density thinned by the surroundings: shade lowers it toward {@code 1 - shade} where the light is low.
     * A shy tree grows no leaves inside a neighbouring block, as nothing can stand there; otherwise its leaves follow
     * its branches, which crown shyness has already shaped.
     *
     * @param density  Leaf density of the tree.
     * @param skeleton The tree's skeleton; a tree without one is left alone.
     * @param around   The tree's surroundings.
     */
    public static DensityField thin(DensityField density, Skeleton skeleton, Surroundings around) {
        boolean shaded = around.shade() > 0 && around.light() != null;
        Surroundings.Neighbours neighbours = around.shy() ? around.neighbours() : null;
        if (density.isEmpty() || skeleton.branches().isEmpty() || (!shaded && neighbours == null)) {
            return density;
        }
        double shade = around.shade();
        return density.scaled((x, y, z) -> {
            if (neighbours != null && neighbours.occupied(x, y, z)) {
                return 0;
            }
            return shaded ? 1 - shade + shade * smoothstep(DARK, BRIGHT, around.lightAt(new Vector3d(x + 0.5, y + 0.5,
                    z + 0.5))) : 1;
        });
    }

    /**
     * 0 below {@code from}, 1 above {@code to}, and an S-shaped ramp between.
     *
     * @param from  Where the ramp starts.
     * @param to    Where the ramp ends.
     * @param value Input value.
     */
    private static double smoothstep(double from, double to, double value) {
        double t = Math.clamp((value - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
