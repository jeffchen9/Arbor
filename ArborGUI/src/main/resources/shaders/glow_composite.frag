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

uniform sampler2D uGlow;
uniform vec2 uOrigin;
uniform vec3 uColor;
uniform float uHalfWidth;
uniform float uRadius;

out vec4 fragColor;

// Fills everything within a fixed distance of the highlighted branches with white. The branch line is drawn on top,
// so what shows is a white border hugging it with no gap. The glow texture holds the distance to the nearest branch,
// so the border follows the outside of the whole shape.
void main() {
    ivec2 texel = clamp(ivec2(gl_FragCoord.xy - uOrigin), ivec2(0), textureSize(uGlow, 0) - 1);
    float closeness = texelFetch(uGlow, texel, 0).r;
    if (closeness <= 0.0) {
        discard;
    }
    float distance = (1.0 - closeness) * uHalfWidth;
    // About one pixel of softness at the outer edge keeps it from stair-stepping.
    float alpha = 1.0 - smoothstep(uRadius - 0.5, uRadius + 0.5, distance);
    if (alpha <= 0.0) {
        discard;
    }
    fragColor = vec4(uColor, alpha);
}
