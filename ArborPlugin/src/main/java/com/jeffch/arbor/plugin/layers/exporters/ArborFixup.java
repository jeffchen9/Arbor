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

package com.jeffch.arbor.plugin.layers.exporters;

import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.Platform;
import org.pepsoft.worldpainter.exporting.ExportSettings;
import org.pepsoft.worldpainter.exporting.Fixup;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;
import org.pepsoft.worldpainter.exporting.WorldExportSettings;
import org.pepsoft.worldpainter.layers.exporters.WPObjectExporter;

import java.io.Serial;
import java.util.List;

/**
 * A tree that reaches across a region border, placed once the regions on both sides are exported: only then is it known
 * what stands where it reaches. WorldPainter's own fixup does the placing and the post-processing; this one first
 * checks that the tree still has room.
 */
final class ArborFixup implements Fixup {
    @Serial
    private static final long serialVersionUID = 1L;
    private final PackedTree tree;
    private final PackedTree snow;
    private final List<PackedTree> bushes;
    private final boolean survival;
    private final boolean cactus;

    /**
     * @param bushes The layer's bush columns and cacti in the tree's way. They are in the world already, but trees go first.
     * @param cactus Whether it is a cactus, which needs room for every part rather than only its foot.
     */
    ArborFixup(PackedTree tree, PackedTree snow, List<PackedTree> bushes, boolean survival, boolean cactus) {
        this.cactus = cactus;
        this.bushes = bushes;
        this.tree = tree;
        this.snow = snow;
        this.survival = survival;
    }

    @Override
    public void fixup(MinecraftWorld world, Dimension dimension, Platform platform,
                      WorldExportSettings worldExportSettings, ExportSettings exportSettings) {
        var planned = tree.unpack();
        var lifted = bushes.stream().map(PackedTree::unpack)
                .filter(column -> Room.lift(world, dimension, Room.inWater(world, dimension, column, true))).toList();
        boolean fits = cactus ? Room.fitsCactus(world, dimension, planned)
                : planned.fallen() ? Room.fitsFallen(world, dimension, planned) : Room.fits(world, dimension, planned);
        if (fits && planned.fallen()) {
            Room.clearForFallen(world, dimension, planned);
        }
        var grown = fits ? Room.inWater(world, dimension, planned, false) : planned;
        if (fits) {
            Room.removeSplitPlants(world, grown);
            Room.clearForRoots(world, grown, survival);
            ArborObject.aboveRoots(grown).ifPresent(object -> new WPObjectExporter.WPObjectFixup(object, grown.x(),
                    grown.z(), grown.base(), WPObjectExporter.Placement.ON_LAND).fixup(world, dimension, platform,
                    worldExportSettings, exportSettings));
            ArborObject.roots(grown).ifPresent(roots -> WPObjectExporter.renderObject(world, dimension, platform,
                    roots, grown.x(), grown.z(), grown.base()));
            TreeBiome.apply(world, grown);
        }
        lifted.forEach(column -> ArborTreeExporter.placeIfClear(world, dimension, platform, column));
        if (fits) {
            if (survival) {
                Room.clearForRoots(world, grown, true);
            }
            // The fixup above has already put WorldPainter's frost back, so the ground under the tree has its snow.
            Snowfall.place(world, snow.unpack());
        }
    }
}
