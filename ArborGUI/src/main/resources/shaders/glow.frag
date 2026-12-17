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

flat in vec2 vStart;
flat in vec2 vEnd;

uniform float uHalfWidth;

out vec4 fragColor;

// Closeness to the nearest segment, a capsule with round ends: 1 on the segment, falling in a straight line to 0 at
// the glow width. Segments are kept by their largest value where they overlap, which is the nearest one, so a joint
// is as clean as the middle of a segment. The composite pass turns this distance into an outline.
void main() {
    vec2 toPixel = gl_FragCoord.xy - vStart;
    vec2 segment = vEnd - vStart;
    float t = clamp(dot(toPixel, segment) / max(dot(segment, segment), 1e-6), 0.0, 1.0);
    float closeness = 1.0 - length(toPixel - segment * t) / uHalfWidth;
    fragColor = vec4(max(closeness, 0.0), 0.0, 0.0, 1.0);
}
