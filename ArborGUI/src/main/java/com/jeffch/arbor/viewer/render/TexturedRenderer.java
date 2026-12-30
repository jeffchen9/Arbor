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

package com.jeffch.arbor.viewer.render;

import com.jeffch.arbor.shape.ShapeClass;
import com.jeffch.arbor.viewer.ViewerState;
import com.jeffch.arbor.viewer.minecraft.TextureAtlas;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.Map;

import static org.lwjgl.opengl.GL33C.*;

/**
 * Draws textured meshes, one per shape class, with the block atlas bound.
 */
public final class TexturedRenderer implements AutoCloseable {
    private static final int STRIDE = TexturedMesher.FLOATS_PER_VERTEX * Float.BYTES;

    private final GlProgram program = GlProgram.load("textured");
    private final Map<ShapeClass, Mesh> meshes = new EnumMap<>(ShapeClass.class);
    private final int atlasTexture;
    /**
     * A forest scene's block ground, drawn on its own so it shows in every view mode and is never hidden with the tree's
     * blocks.
     */
    private final Mesh ground = new Mesh();

    /**
     * Uploads the atlas as a sharp texture and sets up one mesh per shape class.
     *
     * @param atlas Packed block textures.
     */
    public TexturedRenderer(TextureAtlas atlas) {
        atlasTexture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, atlasTexture);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        // No tile gutters, so the mip levels are shrunk tile by tile and each level is read with nearest filtering, which
        // never mixes neighbouring tiles; the blend between levels removes the shimmer of distant leaves.
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, atlas.size(), atlas.size(), 0, GL_RGBA, GL_UNSIGNED_BYTE, atlas.pixels());
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, TextureAtlas.MIP_LEVELS);
        byte[][] mips = atlas.mipmaps();
        for (int level = 1; level <= mips.length; level++) {
            ByteBuffer data = MemoryUtil.memAlloc(mips[level - 1].length).put(mips[level - 1]).flip();
            int width = atlas.size() >> level;
            glTexImage2D(GL_TEXTURE_2D, level, GL_RGBA8, width, width, 0, GL_RGBA, GL_UNSIGNED_BYTE, data);
            MemoryUtil.memFree(data);
        }
        for (ShapeClass shapeClass : ShapeClass.values()) {
            meshes.put(shapeClass, new Mesh());
        }
        for (Mesh mesh : meshes.values()) {
            mesh.layOut();
        }
        ground.layOut();
        glBindVertexArray(0);
    }

    /**
     * Declares one vertex attribute in the shared vertex layout.
     *
     * @param index        Attribute location.
     * @param size         Number of floats.
     * @param offsetFloats Offset in the vertex, in floats.
     */
    private static void attribute(int index, int size, int offsetFloats) {
        glEnableVertexAttribArray(index);
        glVertexAttribPointer(index, size, GL_FLOAT, false, STRIDE, (long) offsetFloats * Float.BYTES);
    }

    /**
     * Replaces each shape class's mesh.
     *
     * @param data Vertex data for each shape class.
     */
    void upload(Map<ShapeClass, float[]> data) {
        data.forEach((shapeClass, vertices) -> {
            Mesh mesh = meshes.get(shapeClass);
            glBindBuffer(GL_ARRAY_BUFFER, mesh.vbo);
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW);
            mesh.vertexCount = vertices.length / TexturedMesher.FLOATS_PER_VERTEX;
        });
    }

    /**
     * Draws the visible shapes into a shadow map, with transparent texels left out.
     *
     * @param depth Shadow depth shader.
     * @param state View settings, which decide what is visible.
     */
    void drawDepth(GlProgram depth, ViewerState state) {
        depth.setInt("uCutout", 1);
        depth.setInt("uAtlas", 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, atlasTexture);
        glDisable(GL_CULL_FACE);
        meshes.forEach((shapeClass, mesh) -> {
            if (mesh.vertexCount > 0 && state.isVisible(shapeClass)) {
                glBindVertexArray(mesh.vao);
                glDrawArrays(GL_TRIANGLES, 0, mesh.vertexCount);
            }
        });
        glBindVertexArray(0);
    }

    /**
     * Draws with realistic lighting when given a shadow map, otherwise with Minecraft face shading.
     *
     * @param viewProjection Combined view and projection matrix.
     * @param state          View settings, which decide what is visible.
     * @param shadows        Shadow map, or null for Minecraft face shading.
     * @param occlusion      Occupancy for ambient occlusion, or null for none.
     */
    void draw(Matrix4f viewProjection, ViewerState state, ShadowMap shadows, OcclusionVolume occlusion) {
        program.use();
        program.setMatrix("uViewProjection", viewProjection);
        program.setInt("uAtlas", 0);
        ShadowMap.apply(program, shadows);
        OcclusionVolume.apply(program, occlusion);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, atlasTexture);
        glDisable(GL_CULL_FACE);
        meshes.forEach((shapeClass, mesh) -> {
            if (mesh.vertexCount > 0 && state.isVisible(shapeClass)) {
                program.setInt("uTranslucent", ViewerState.FOLIAGE.contains(shapeClass) ? 1 : 0);
                glBindVertexArray(mesh.vao);
                glDrawArrays(GL_TRIANGLES, 0, mesh.vertexCount);
            }
        });
        glBindVertexArray(0);
    }

    /**
     * Frees every mesh, the atlas texture and the shader.
     */
    @Override
    public void close() {
        meshes.values().forEach(mesh -> {
            glDeleteBuffers(mesh.vbo);
            glDeleteVertexArrays(mesh.vao);
        });
        glDeleteBuffers(ground.vbo);
        glDeleteVertexArrays(ground.vao);
        glDeleteTextures(atlasTexture);
        program.close();
    }

    /**
     * Replaces the forest scene's ground.
     *
     * @param vertices Vertex data from {@link TexturedMesher#terrain}.
     */
    void uploadGround(float[] vertices) {
        glBindBuffer(GL_ARRAY_BUFFER, ground.vbo);
        glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW);
        ground.vertexCount = vertices.length / TexturedMesher.FLOATS_PER_VERTEX;
    }

    /**
     * Whether a forest scene's ground has been uploaded.
     */
    boolean hasGround() {
        return ground.vertexCount > 0;
    }

    /**
     * Draws the forest scene's ground with realistic lighting when given a shadow map, otherwise with Minecraft face
     * shading.
     *
     * @param viewProjection Combined view and projection matrix.
     * @param shadows        Shadow map, or null for Minecraft face shading.
     * @param occlusion      Occupancy for ambient occlusion, or null for none.
     */
    void drawGround(Matrix4f viewProjection, ShadowMap shadows, OcclusionVolume occlusion) {
        program.use();
        program.setMatrix("uViewProjection", viewProjection);
        program.setInt("uAtlas", 0);
        program.setInt("uTranslucent", 0);
        ShadowMap.apply(program, shadows);
        OcclusionVolume.apply(program, occlusion);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, atlasTexture);
        glDisable(GL_CULL_FACE);
        glBindVertexArray(ground.vao);
        glDrawArrays(GL_TRIANGLES, 0, ground.vertexCount);
        glBindVertexArray(0);
    }

    /**
     * One shape class's vertex array, buffer and vertex count.
     */
    private static final class Mesh {
        final int vao = glGenVertexArrays();
        final int vbo = glGenBuffers();
        int vertexCount;

        /**
         * Points the vertex array at the buffer's position, normal, texture position and tint.
         */
        void layOut() {
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            attribute(0, 3, 0);
            attribute(1, 3, 3);
            attribute(2, 2, 6);
            attribute(3, 3, 8);
        }
    }
}
