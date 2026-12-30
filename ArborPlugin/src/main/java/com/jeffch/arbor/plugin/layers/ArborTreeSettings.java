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

package com.jeffch.arbor.plugin.layers;

import org.jspecify.annotations.Nullable;
import org.pepsoft.worldpainter.layers.Layer;
import org.pepsoft.worldpainter.layers.exporters.ExporterSettings;

/**
 * The layer as the open settings window has it. The exporter has no settings of its own, but WorldPainter's Edit Layer
 * dialog asks them for the layer each time it draws its preview.
 */
public final class ArborTreeSettings implements ExporterSettings {
    // Set by the window, read by the thread that draws the preview.
    private volatile @Nullable ArborTree layer;

    public void setLayer(ArborTree layer) {
        this.layer = layer;
    }

    @Override
    public boolean isApplyEverywhere() {
        return false;
    }

    @Override
    public @Nullable Layer getLayer() {
        return layer;
    }

    @Override
    public ArborTreeSettings clone() {
        return this;
    }
}
