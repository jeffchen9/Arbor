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

package com.jeffch.arbor.mcp;

import com.jeffch.arbor.foliage.DensityGenerator;
import com.jeffch.arbor.pipeline.GeneratedTree;
import com.jeffch.arbor.pipeline.TreeGenerator;
import com.jeffch.arbor.pipeline.TrunkMeasure;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.TreeSettings;
import com.jeffch.arbor.shape.BranchLevels;
import com.jeffch.arbor.shape.ShapeGrid;
import com.jeffch.arbor.viewer.ViewerState;
import com.jeffch.arbor.viewer.ui.StatsPanel;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The numbers the generate tool and the other tools' replies give for a tree: its size, crown, trunk, foliage, blocks
 * and where its parts come from.
 */
public final class TreeSummary {
    private TreeSummary() {
    }

    /**
     * Builds the tree and sums it up: its size, the shape of its crown and trunk, where the leaves are, and its blocks,
     * so a tree can be compared with a photo in numbers as well as by eye.
     *
     * @param file Preset file.
     */
    static String generate(Path file, long seed) {
        return ArborTools.guarded(() -> {
            PresetDocument document = ArborTools.open(file);
            SpeciesPreset preset = document.preset();
            return describe(TreeGenerator.generate(preset, seed), preset) + BlockLookup.blockWarning(document);
        });
    }

    /**
     * The {@link #generate} summary of several seeds, one line each after a heading, for render_variations.
     *
     * @param file  Preset file.
     * @param seed  First seed.
     * @param count Number of seeds.
     */
    static String variationsSummary(Path file, long seed, long count) {
        return ArborTools.guarded(() -> {
            var preset = ArborTools.open(file).preset();
            StringBuilder lines = new StringBuilder("Seeds " + seed + " to " + (seed + count - 1)
                    + ", front view, one scale.");
            for (long next = seed; next < seed + count; next++) {
                lines.append("\nSeed ").append(next).append(": ").append(describe(TreeGenerator.generate(preset, next), preset));
            }
            return lines.toString();
        });
    }

    static String describe(GeneratedTree tree, SpeciesPreset preset) {
        ShapeGrid shapes = tree.shapes();
        if (shapes.isEmpty()) {
            return "an empty tree: nothing grew";
        }
        int[] min = shapes.min();
        int[] max = shapes.max();
        int height = max[1] - min[1] + 1;
        // Leaf blocks and the plant layers that grow in the crown, such as a willow's hanging strands.
        int[] leafLow = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] leafHigh = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        long[] leaves = new long[2];
        shapes.forEachSorted((x, y, z, shape) -> {
            if (ViewerState.FOLIAGE.contains(shape.shapeClass())) {
                int[] at = {x, y, z};
                for (int i = 0; i < 3; i++) {
                    leafLow[i] = Math.min(leafLow[i], at[i]);
                    leafHigh[i] = Math.max(leafHigh[i], at[i]);
                }
                leaves[0]++;
                if (y - min[1] >= height / 2.0) {
                    leaves[1]++;
                }
            }
        });
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%d wide × %d tall × %d deep, %,d blocks.",
                max[0] - min[0] + 1, height, max[2] - min[2] + 1,
                shapes.counts().values().stream().mapToInt(Integer::intValue).sum()));
        TreeSettings.Kind kind = preset.tree().kind();
        boolean isTree = kind == TreeSettings.Kind.TREE;
        if (!isTree) {
            text.append(" A ").append(kind.toString().toLowerCase(Locale.ROOT)).append('.');
        } else if (leaves[0] == 0) {
            text.append(" Crown: no foliage.");
        } else {
            int crownWidth = Math.max(leafHigh[0] - leafLow[0], leafHigh[2] - leafLow[2]) + 1;
            int crownHeight = leafHigh[1] - leafLow[1] + 1;
            text.append(String.format(Locale.ROOT, " Crown: lowest foliage at %d%% of the height; %d wide, %.1f × its own"
                            + " height.", Math.round(100.0 * (leafLow[1] - min[1]) / height), crownWidth,
                    crownWidth / (double) crownHeight));
        }
        if (isTree && !tree.skeleton().branches().isEmpty()) {
            text.append(String.format(Locale.ROOT, " Trunk: %.1f blocks across at breast height.",
                    TrunkMeasure.breastDiameter(tree)));
        }
        if (isTree && leaves[0] > 0) {
            text.append(String.format(Locale.ROOT, " Foliage: %d%% of it is in the top half of the tree.",
                    Math.round(100.0 * leaves[1] / leaves[0])));
        }
        String counts = StatsPanel.SHAPE_LABELS.entrySet().stream()
                .filter(entry -> shapes.counts().getOrDefault(entry.getKey(), 0) > 0)
                .map(entry -> String.format(Locale.ROOT, "%s %,d", entry.getValue(), shapes.counts().get(entry.getKey())))
                .collect(Collectors.joining(", "));
        return text.append(" Blocks: ").append(counts).append('.').append(isTree ? parts(tree, preset) : "").toString();
    }

    /**
     * Where the tree's parts come from: branches and wood blocks per level, leaf clusters per leaf generator and plants
     * per plant layer, so a part that vanished can be traced to the setting behind it.
     *
     * @param tree   The generated tree.
     * @param preset The design as written.
     */
    private static String parts(GeneratedTree tree, SpeciesPreset preset) {
        Map<Integer, Integer> wood = BranchLevels.woodCounts(tree.shapes(), tree.skeleton());
        List<String> levels = new ArrayList<>();
        for (int i = 0; i < preset.levels().size(); i++) {
            int level = i;
            long branches = tree.skeleton().branches().stream().filter(branch -> branch.level() == level).count();
            levels.add(String.format(Locale.ROOT, "%s %,d (%,d wood blocks)", preset.levels().get(i).name(), branches,
                    wood.getOrDefault(i, 0)));
        }
        StringBuilder text = new StringBuilder(" Branches by level: ").append(String.join(", ", levels)).append('.');
        if (!preset.leaves().isEmpty()) {
            List<Integer> clusters = DensityGenerator.clusterCounts(tree.skeleton(),
                    TreeGenerator.effective(preset, tree.seed()), tree.seed());
            List<String> leaves = new ArrayList<>();
            for (int i = 0; i < clusters.size(); i++) {
                String parent = preset.leaves().get(i).parent();
                long on = tree.skeleton().branches().stream().filter(branch -> branch.levelName().equals(parent)).count();
                leaves.add(String.format(Locale.ROOT, "leaves[%d] %,d on %,d %s branches", i, clusters.get(i), on, parent));
            }
            text.append(" Leaf clusters: ").append(String.join(", ", leaves)).append('.');
        }
        if (!preset.shapes().conquest() && !preset.plantLayers().isEmpty()) {
            List<String> layers = preset.plantLayers().stream().map(layer -> tree.plants().containsKey(layer.name())
                    ? String.format(Locale.ROOT, "%s %,d", layer.name(), tree.plants().get(layer.name()))
                    : layer.name() + " off on this seed").toList();
            text.append(" Plants by layer, after floating ones are removed: ").append(String.join(", ", layers)).append('.');
        }
        return text.toString();
    }
}
