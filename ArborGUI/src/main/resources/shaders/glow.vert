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
#version 330 core

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aOther;
layout(location = 2) in float aSide;
layout(location = 3) in float aEnd;

uniform mat4 uViewProjection;
uniform vec2 uViewport;
uniform float uHalfWidth;

// The segment's two ends in pixels, the same for every corner, so the fragment can measure its distance to it.
flat out vec2 vStart;
flat out vec2 vEnd;

// Each segment covers a screen-aligned box around it, padded by the glow's width on every side.
void main() {
    // Every corner works out the segment from start to end, whichever end it sits on.
    vec3 startWorld = aEnd > 0.5 ? aOther : aPosition;
    vec3 endWorld = aEnd > 0.5 ? aPosition : aOther;
    vec4 p = uViewProjection * vec4(startWorld, 1.0);
    vec4 q = uViewProjection * vec4(endWorld, 1.0);
    // A segment that reaches behind the camera has no sensible screen position; leave it out.
    if (p.w < 0.01 || q.w < 0.01) {
        vStart = vec2(0.0);
        vEnd = vec2(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    vec2 a = (p.xy / p.w * 0.5 + 0.5) * uViewport;
    vec2 b = (q.xy / q.w * 0.5 + 0.5) * uViewport;
    vec2 toEnd = b - a;
    float segmentLength = length(toEnd);
    vec2 along = segmentLength < 1e-4 ? vec2(1.0, 0.0) : toEnd / segmentLength;
    vec2 across = vec2(-along.y, along.x);
    float pad = uHalfWidth + 1.0;
    vec2 corner = (aEnd > 0.5 ? b + along * pad : a - along * pad) + across * aSide * pad;
    vStart = a;
    vEnd = b;
    gl_Position = vec4(corner / uViewport * 2.0 - 1.0, 0.0, 1.0);
}
