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

import org.joml.Matrix4f;

import java.util.Arrays;

import static org.lwjgl.opengl.GL33C.*;

/**
 * Draws a thin white border around line segments, hugging them. Each pixel's distance to the nearest
 * segment is drawn into a texture of its own, then turned into the border as it is laid over the scene, so joints and
 * overlaps look the same as the middle of a segment and the border follows the outside of the whole shape.
 */
public final class GlowRenderer implements AutoCloseable {
    private static final int FLOATS_PER_VERTEX = 8;
    private static final float HALF_WIDTH_PIXELS = 6f;
    /**
     * How far the white border reaches from the segment's center, in pixels; the 1 pixel branch line is drawn on top.
     */
    private static final float OUTLINE_RADIUS_PIXELS = 3f;
    /**
     * Texture unit for the distance texture, clear of the shadow map's and the occlusion volume's.
     */
    private static final int TEXTURE_UNIT = 5;

    private final GlProgram program = GlProgram.load("glow");
    private final GlProgram composite = GlProgram.load("glow_composite");
    private final int vao = glGenVertexArrays();
    private final int emptyVao = glGenVertexArrays();
    private final int vbo = glGenBuffers();
    private final int framebuffer = glGenFramebuffers();
    private final int texture = glGenTextures();
    private int textureWidth;
    private int textureHeight;
    private int vertexCount;

    /**
     * Sets up a vertex layout of position, the other end of the segment, and which side of the line the vertex is on, and whether it is at the segment's end.
     */
    public GlowRenderer() {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, stride, 3L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 1, GL_FLOAT, false, stride, 6L * Float.BYTES);
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 1, GL_FLOAT, false, stride, 7L * Float.BYTES);
        glBindVertexArray(0);
    }

    /**
     * Replaces the segments being drawn.
     *
     * @param segments Segments to outline.
     */
    public void upload(Segments segments) {
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, segments.toArray(), GL_STATIC_DRAW);
        vertexCount = segments.vertexCount();
    }

    /**
     * Draws the outline over what is already drawn in the current viewport. Overlaps keep the nearest distance, so a tangle
     * of branches does not add up to solid white. Leaves the framebuffer, viewport, scissor and blend state as found.
     *
     * @param viewProjection Combined view and projection matrix.
     * @param r              Glow red, from 0 to 1.
     * @param g              Glow green, from 0 to 1.
     * @param b              Glow blue, from 0 to 1.
     */
    public void draw(Matrix4f viewProjection, float r, float g, float b) {
        if (vertexCount == 0) {
            return;
        }
        int[] viewport = new int[4];
        glGetIntegerv(GL_VIEWPORT, viewport);
        int width = Math.max(1, viewport[2]);
        int height = Math.max(1, viewport[3]);
        int drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        boolean blend = glIsEnabled(GL_BLEND);
        boolean scissor = glIsEnabled(GL_SCISSOR_TEST);
        int blendEquation = glGetInteger(GL_BLEND_EQUATION_RGB);
        int blendEquationAlpha = glGetInteger(GL_BLEND_EQUATION_ALPHA);
        int srcRgb = glGetInteger(GL_BLEND_SRC_RGB);
        int dstRgb = glGetInteger(GL_BLEND_DST_RGB);
        int srcAlpha = glGetInteger(GL_BLEND_SRC_ALPHA);
        int dstAlpha = glGetInteger(GL_BLEND_DST_ALPHA);
        float[] clearColor = new float[4];
        glGetFloatv(GL_COLOR_CLEAR_VALUE, clearColor);

        // First the closeness to the nearest segment, into its own texture: overlapping segments keep the brightest value, so the
        // branch reads as one smooth shape with round joints.
        ensureSize(width, height);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glViewport(0, 0, width, height);
        glDisable(GL_SCISSOR_TEST);
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        program.use();
        program.setMatrix("uViewProjection", viewProjection);
        program.setVec2("uViewport", width, height);
        program.setFloat("uHalfWidth", HALF_WIDTH_PIXELS);
        glEnable(GL_BLEND);
        glBlendEquation(GL_MAX);
        glBindVertexArray(vao);
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);

        // Then that strength laid over the scene in one colour.
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        if (scissor) {
            glEnable(GL_SCISSOR_TEST);
        }
        glClearColor(clearColor[0], clearColor[1], clearColor[2], clearColor[3]);
        glActiveTexture(GL_TEXTURE0 + TEXTURE_UNIT);
        glBindTexture(GL_TEXTURE_2D, texture);
        composite.use();
        composite.setInt("uGlow", TEXTURE_UNIT);
        composite.setVec2("uOrigin", viewport[0], viewport[1]);
        composite.setVec3("uColor", r, g, b);
        composite.setFloat("uHalfWidth", HALF_WIDTH_PIXELS);
        composite.setFloat("uRadius", OUTLINE_RADIUS_PIXELS);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glBindVertexArray(emptyVao);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glBindVertexArray(0);
        glActiveTexture(GL_TEXTURE0);

        glBlendEquationSeparate(blendEquation, blendEquationAlpha);
        glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        if (!blend) {
            glDisable(GL_BLEND);
        }
    }

    /**
     * Resizes the distance texture to match the pane being drawn.
     */
    private void ensureSize(int width, int height) {
        if (width == textureWidth && height == textureHeight) {
            return;
        }
        textureWidth = width;
        textureHeight = height;
        glActiveTexture(GL_TEXTURE0 + TEXTURE_UNIT);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R16F, width, height, 0, GL_RED, GL_FLOAT, (java.nio.ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glActiveTexture(GL_TEXTURE0);
        int previous = glGetInteger(GL_FRAMEBUFFER_BINDING);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("glow framebuffer is incomplete");
        }
        glBindFramebuffer(GL_FRAMEBUFFER, previous);
    }

    /**
     * Frees the GPU buffers, texture and shaders.
     */
    @Override
    public void close() {
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
        glDeleteVertexArrays(emptyVao);
        glDeleteFramebuffers(framebuffer);
        glDeleteTextures(texture);
        program.close();
        composite.close();
    }

    /**
     * A growable list of segments, each stored as the two triangles of the box the glow is drawn in.
     */
    public static final class Segments {
        private float[] data = new float[1024];
        private int size;

        /**
         * Adds a segment between two points.
         */
        public void add(float x1, float y1, float z1, float x2, float y2, float z2) {
            // Corners as (end, side): the start's two corners and the end's two, split into two triangles.
            put(x1, y1, z1, x2, y2, z2, -1, 0);
            put(x1, y1, z1, x2, y2, z2, 1, 0);
            put(x2, y2, z2, x1, y1, z1, -1, 1);
            put(x1, y1, z1, x2, y2, z2, 1, 0);
            put(x2, y2, z2, x1, y1, z1, -1, 1);
            put(x2, y2, z2, x1, y1, z1, 1, 1);
        }

        private void put(float x, float y, float z, float ox, float oy, float oz, float side, float end) {
            if (size + FLOATS_PER_VERTEX > data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = x;
            data[size++] = y;
            data[size++] = z;
            data[size++] = ox;
            data[size++] = oy;
            data[size++] = oz;
            data[size++] = side;
            data[size++] = end;
        }

        /**
         * The vertex data, trimmed to what was added.
         */
        float[] toArray() {
            return Arrays.copyOf(data, size);
        }

        /**
         * The number of vertices added.
         */
        int vertexCount() {
            return size / FLOATS_PER_VERTEX;
        }
    }
}
