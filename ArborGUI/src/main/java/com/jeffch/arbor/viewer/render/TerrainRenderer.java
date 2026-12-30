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

import com.jeffch.arbor.viewer.minecraft.ModelQuad;
import com.jeffch.arbor.viewer.minecraft.TerrainBlocks;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.List;

import static org.lwjgl.opengl.GL33C.*;

/**
 * A forest scene's block ground in plain colours, for when there are no Minecraft textures: grass green tops and dirt
 * brown sides, lit like the blocks and receiving the trees' shadows in realistic lighting.
 */
public final class TerrainRenderer implements AutoCloseable {
    /**
     * Position then normal, three floats each.
     */
    public static final int FLOATS_PER_VERTEX = 6;
    /**
     * Grass green.
     */
    static final float[] GRASS = {0.37f, 0.58f, 0.25f};
    /**
     * Dirt brown.
     */
    static final float[] DIRT = {0.47f, 0.33f, 0.22f};
    /**
     * The corners of each face of a unit block, in {@link ModelQuad.Direction3} order.
     */
    private static final float[][][] CORNERS = {
            {{0, 0, 0}, {1, 0, 0}, {1, 0, 1}, {0, 0, 1}},
            {{0, 1, 1}, {1, 1, 1}, {1, 1, 0}, {0, 1, 0}},
            {{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}},
            {{0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}},
            {{0, 0, 0}, {0, 0, 1}, {0, 1, 1}, {0, 1, 0}},
            {{1, 0, 1}, {1, 0, 0}, {1, 1, 0}, {1, 1, 1}}};
    private static final float[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int[] TRIANGLES = {0, 1, 2, 0, 2, 3};

    private final GlProgram program = GlProgram.load("shape");
    private final Mesh grass = new Mesh();
    private final Mesh dirt = new Mesh();

    /**
     * Sets up empty meshes.
     */
    TerrainRenderer() {
        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        for (Mesh mesh : new Mesh[]{grass, dirt}) {
            glBindVertexArray(mesh.vao);
            glBindBuffer(GL_ARRAY_BUFFER, mesh.vbo);
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
            glEnableVertexAttribArray(1);
            glVertexAttribPointer(1, 3, GL_FLOAT, false, stride, 3L * Float.BYTES);
        }
        glBindVertexArray(0);
    }

    /**
     * The faces as plain-colour triangles: grass block tops green, all other faces brown.
     *
     * @param faces Visible faces, as from {@link TerrainBlocks#faces}.
     */
    public static Flat mesh(List<TerrainBlocks.Face> faces) {
        float[] green = new float[faces.size() * TRIANGLES.length * FLOATS_PER_VERTEX];
        float[] brown = new float[green.length];
        int greenAt = 0;
        int brownAt = 0;
        for (TerrainBlocks.Face face : faces) {
            boolean top = face.grass() && face.side() == ModelQuad.Direction3.UP;
            float[] out = top ? green : brown;
            int at = top ? greenAt : brownAt;
            int side = face.side().ordinal();
            for (int corner : TRIANGLES) {
                float[] point = CORNERS[side][corner];
                out[at++] = face.x() + point[0];
                out[at++] = face.y() + point[1];
                out[at++] = face.z() + point[2];
                out[at++] = NORMALS[side][0];
                out[at++] = NORMALS[side][1];
                out[at++] = NORMALS[side][2];
            }
            if (top) {
                greenAt = at;
            } else {
                brownAt = at;
            }
        }
        return new Flat(Arrays.copyOf(green, greenAt), Arrays.copyOf(brown, brownAt));
    }

    /**
     * Replaces the ground.
     *
     * @param flat Meshes from {@link #mesh}.
     */
    void upload(Flat flat) {
        grass.upload(flat.grass());
        dirt.upload(flat.dirt());
    }

    /**
     * Draws the ground, with tree shadows when a shadow map is given.
     *
     * @param viewProjection Combined view and projection matrix.
     * @param shadows        Shadow map, or null for Minecraft face shading.
     * @param occlusion      Occupancy for ambient occlusion, or null for none.
     */
    void draw(Matrix4f viewProjection, ShadowMap shadows, OcclusionVolume occlusion) {
        program.use();
        program.setMatrix("uViewProjection", viewProjection);
        program.setInt("uTranslucent", 0);
        ShadowMap.apply(program, shadows);
        OcclusionVolume.apply(program, occlusion);
        for (Mesh mesh : new Mesh[]{grass, dirt}) {
            if (mesh.vertexCount > 0) {
                float[] color = mesh == grass ? GRASS : DIRT;
                program.setVec3("uColor", color[0], color[1], color[2]);
                glBindVertexArray(mesh.vao);
                glDrawArrays(GL_TRIANGLES, 0, mesh.vertexCount);
            }
        }
        glBindVertexArray(0);
    }

    /**
     * Frees the GPU buffers and shader.
     */
    @Override
    public void close() {
        for (Mesh mesh : new Mesh[]{grass, dirt}) {
            glDeleteBuffers(mesh.vbo);
            glDeleteVertexArrays(mesh.vao);
        }
        program.close();
    }

    /**
     * Two block meshes in plain colours.
     *
     * @param grass Vertices of grass tops.
     * @param dirt  Vertices of everything else.
     */
    public record Flat(float[] grass, float[] dirt) {
    }

    /**
     * One colour's vertex array, buffer and vertex count.
     */
    private static final class Mesh {
        final int vao = glGenVertexArrays();
        final int vbo = glGenBuffers();
        int vertexCount;

        /**
         * Replaces the vertices.
         *
         * @param vertices Position and normal of each vertex.
         */
        void upload(float[] vertices) {
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW);
            vertexCount = vertices.length / FLOATS_PER_VERTEX;
        }
    }
}
