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

import com.jeffch.arbor.scene.SnowCover;
import com.jeffch.arbor.scene.Woodland;
import org.pepsoft.minecraft.Material;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;
import org.pepsoft.worldpainter.layers.exporters.FrostExporter;

import java.awt.*;
import java.util.HashSet;
import java.util.Set;

import static org.pepsoft.minecraft.Constants.MC_SNOW;
import static org.pepsoft.minecraft.Constants.MC_SNOW_BLOCK;

/**
 * Puts a tree's snow into the world once everything that could be under it stands.
 */
final class Snowfall {
    private Snowfall() {
    }

    /**
     * Lets WorldPainter's frost snow on the columns that get blocks of snow. It goes down through logs and leaves but
     * stops at a block of snow, so doing it later would leave the ground beneath bare.
     */
    static void frostBeneath(MinecraftWorld world, Woodland.Tree snow, FrostExporter frost) {
        Set<Point> columns = new HashSet<>();
        for (Woodland.Block block : snow.blocks()) {
            if (block.state().equals(SnowCover.SNOW_BLOCK)) {
                columns.add(new Point(snow.x() + block.x(), snow.z() + block.z()));
            }
        }
        for (Point column : columns) {
            Rectangle area = new Rectangle(column.x, column.y, 1, 1);
            frost.addFeatures(area, area, world);
        }
    }

    /**
     * Places the snow, except where another tree or the ground has taken the place of what it lay on.
     */
    static void place(MinecraftWorld world, Woodland.Tree snow) {
        for (Woodland.Block block : snow.blocks()) {
            int x = snow.x() + block.x();
            int y = snow.z() + block.z();
            int z = snow.base() + block.y();
            if (z >= world.getMaxHeight()) {
                continue;
            }
            Material there = world.getMaterialAt(x, y, z);
            Material material = ArborObject.material(block.state());
            boolean fits = material.isNamed(MC_SNOW)
                    ? holdsSnow(world.getMaterialAt(x, y, z - 1)) && isThinner(there, material)
                    : material.isNamed(MC_SNOW_BLOCK) ? there.isPropertySet("axis")
                    : there.name.endsWith(material.name.substring(material.name.lastIndexOf('_')));
            if (fits) {
                world.setMaterialAt(x, y, z, material);
            }
        }
    }

    /**
     * Whether snow stays on a block. Most crowns are largely plants, which hold it as they hold each other.
     */
    private static boolean holdsSnow(Material below) {
        if (below.name.startsWith("conquest:")) {
            return SnowCover.holdsSnow(below.name + below.getProperties());
        }
        return below.canSupportSnow || below.insubstantial && !below.containsWater() && !below.isNamed(MC_SNOW);
    }

    /**
     * Whether snow can lie where a block is now: in air, over a small plant, or over thinner snow.
     */
    private static boolean isThinner(Material there, Material snow) {
        return there == Material.AIR || (there.isNamed(MC_SNOW)
                ? there.getProperty(Material.LAYERS) < snow.getProperty(Material.LAYERS)
                : there.insubstantial && !there.containsWater() && !there.isPropertySet("half"));
    }
}
