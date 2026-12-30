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

package com.jeffch.arbor.export;

import com.jeffch.arbor.pipeline.GeneratedTree;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The file formats a tree can be exported as. All hold the same blocks.
 */
public enum ExportFormat {
    SCHEM("Schematic (.schem)"),
    LITEMATIC("Litematica (.litematic)"),
    NBT("Vanilla structure (.nbt)");

    /**
     * Shown wherever someone choosing the format would see it.
     */
    public static final String NBT_LIMIT = "A vanilla structure block loads at most 48x48x48 blocks.";

    private final String label;

    ExportFormat(String label) {
        this.label = label;
    }

    /**
     * The format with this extension, in any case.
     *
     * @param name Extension such as {@code litematic}.
     * @throws IllegalArgumentException Naming the formats, when there is no such one.
     */
    public static ExportFormat parse(String name) {
        return Arrays.stream(values()).filter(format -> format.extension().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("format must be one of " + Arrays.stream(values())
                        .map(ExportFormat::extension).collect(Collectors.joining(", "))));
    }

    public String extension() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Writes gzip-compressed NBT. The stream is finished but left open for the caller to close.
     *
     * @param out         Stream to write to.
     * @param tree        Tree to write.
     * @param name        Name stored in the file, where the format has one.
     * @param dataVersion Minecraft data version stored in the file.
     */
    public void write(OutputStream out, GeneratedTree tree, String name, int dataVersion) throws IOException {
        write(out, tree, name, dataVersion, 0);
    }

    /**
     * Writes gzip-compressed NBT with the trunk continued below the paste point. The stream is finished but left open
     * for the caller to close.
     *
     * @param out         Stream to write to.
     * @param tree        Tree to write.
     * @param name        Name stored in the file, where the format has one.
     * @param dataVersion Minecraft data version stored in the file.
     * @param rootDepth   Blocks the trunk's bottom layer continues below the paste point, from 0 to
     *                    {@value BatchExporter#MAX_ROOT_DEPTH}; 0 writes the tree as it is.
     */
    public void write(OutputStream out, GeneratedTree tree, String name, int dataVersion, int rootDepth)
            throws IOException {
        write(out, new BlockBox(tree, rootDepth), name, dataVersion);
    }

    /**
     * Writes a box's blocks as gzip-compressed NBT. The stream is finished but left open for the caller to close.
     *
     * @param out         Stream to write to.
     * @param box         Blocks to write.
     * @param name        Name stored in the file, where the format has one.
     * @param dataVersion Minecraft data version stored in the file.
     */
    void write(OutputStream out, BlockBox box, String name, int dataVersion) throws IOException {
        switch (this) {
            case SCHEM -> SchemWriter.write(out, box, name, dataVersion);
            case LITEMATIC -> LitematicWriter.write(out, box, name, dataVersion);
            case NBT -> StructureWriter.write(out, box, dataVersion);
        }
    }

    @Override
    public String toString() {
        return label;
    }
}
