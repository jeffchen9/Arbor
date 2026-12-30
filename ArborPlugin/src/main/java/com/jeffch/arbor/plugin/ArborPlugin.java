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

package com.jeffch.arbor.plugin;

import com.jeffch.arbor.plugin.layers.ArborTree;
import com.jeffch.arbor.plugin.layers.editors.ArborTreeEditor;
import org.jspecify.annotations.Nullable;
import org.pepsoft.worldpainter.Platform;
import org.pepsoft.worldpainter.layers.CustomLayer;
import org.pepsoft.worldpainter.layers.Layer;
import org.pepsoft.worldpainter.layers.LayerEditor;
import org.pepsoft.worldpainter.plugins.AbstractPlugin;
import org.pepsoft.worldpainter.plugins.CustomLayerProvider;
import org.pepsoft.worldpainter.plugins.LayerEditorProvider;

import java.util.List;

/**
 * Adds the Arbor tree layer to WorldPainter. Named in the {@code org.pepsoft.worldpainter.plugins} resource.
 */
@SuppressWarnings("unused") // Instantiated by WorldPainter
public final class ArborPlugin extends AbstractPlugin implements CustomLayerProvider, LayerEditorProvider {
    public ArborPlugin() {
        super("Arbor", Version.VERSION);
    }

    @Override
    public List<Class<? extends CustomLayer>> getCustomLayers() {
        return List.of(ArborTree.class);
    }

    @SuppressWarnings("unchecked") // Guaranteed by the if statement
    @Override
    public <L extends Layer> @Nullable LayerEditor<L> createLayerEditor(Platform platform, Class<L> layerType) {
        return layerType == ArborTree.class ? (LayerEditor<L>) new ArborTreeEditor() : null;
    }
}
