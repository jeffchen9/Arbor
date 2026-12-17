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

in vec2 vNdc;

uniform mat4 uInverseViewProjection;
uniform vec3 uEye;
uniform vec3 uBoxMin;
uniform vec3 uBoxSize;
uniform float uThreshold;
uniform float uOpacity;
uniform float uStep;
uniform sampler3D uDensity;
uniform sampler2D uDepth;
uniform usampler3D uOwner;
uniform int uLeafView;
uniform int uActiveMask;
uniform vec3 uOwnerColors[32];

out vec4 fragColor;

const int MAX_STEPS = 1200;

vec3 unproject(float ndcDepth) {
    vec4 point = uInverseViewProjection * vec4(vNdc, ndcDepth, 1.0);
    return point.xyz / point.w;
}

// Cubic B-spline sample of the density, built from 8 linear fetches. Plain linear filtering has a crease at every
// voxel boundary, which shows as blocks in the cloud; this is smooth across voxels.
float smoothDensity(vec3 position) {
    vec3 coord = position - uBoxMin - 0.5;
    vec3 index = floor(coord);
    vec3 f = coord - index;
    vec3 f2 = f * f;
    vec3 f3 = f2 * f;
    vec3 w0 = (1.0 - f) * (1.0 - f) * (1.0 - f) / 6.0;
    vec3 w1 = (3.0 * f3 - 6.0 * f2 + 4.0) / 6.0;
    vec3 w2 = (-3.0 * f3 + 3.0 * f2 + 3.0 * f + 1.0) / 6.0;
    vec3 w3 = f3 / 6.0;
    vec3 g0 = w0 + w1;
    vec3 g1 = w2 + w3;
    // Where to fetch so one linear read blends two neighbouring voxels in the right proportion.
    vec3 h0 = (index - 0.5 + w1 / g0) / uBoxSize;
    vec3 h1 = (index + 1.5 + w3 / g1) / uBoxSize;
    float low = g0.y * (g0.x * texture(uDensity, vec3(h0.x, h0.y, h0.z)).r + g1.x * texture(uDensity, vec3(h1.x, h0.y, h0.z)).r)
            + g1.y * (g0.x * texture(uDensity, vec3(h0.x, h1.y, h0.z)).r + g1.x * texture(uDensity, vec3(h1.x, h1.y, h0.z)).r);
    float high = g0.y * (g0.x * texture(uDensity, vec3(h0.x, h0.y, h1.z)).r + g1.x * texture(uDensity, vec3(h1.x, h0.y, h1.z)).r)
            + g1.y * (g0.x * texture(uDensity, vec3(h0.x, h1.y, h1.z)).r + g1.x * texture(uDensity, vec3(h1.x, h1.y, h1.z)).r);
    return clamp(g0.z * low + g1.z * high, 0.0, 1.0);
}

float dither() {
    return fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec3 ray = normalize(unproject(1.0) - uEye);
    vec3 inverseRay = 1.0 / (abs(ray) + vec3(1e-6)) * sign(ray + vec3(1e-9));
    vec3 toMin = (uBoxMin - uEye) * inverseRay;
    vec3 toMax = (uBoxMin + uBoxSize - uEye) * inverseRay;
    vec3 nearPlanes = min(toMin, toMax);
    vec3 farPlanes = max(toMin, toMax);
    float enter = max(max(nearPlanes.x, nearPlanes.y), max(nearPlanes.z, 0.0));
    float leave = min(farPlanes.x, min(farPlanes.y, farPlanes.z));
    if (leave <= enter) {
        discard;
    }

    float sceneDepth = texelFetch(uDepth, ivec2(gl_FragCoord.xy), 0).r;
    if (sceneDepth < 1.0) {
        leave = min(leave, length(unproject(sceneDepth * 2.0 - 1.0) - uEye));
    }
    if (leave <= enter) {
        discard;
    }

    vec3 color = vec3(0.0);
    float alpha = 0.0;
    float distanceAlong = enter + uStep * dither();
    for (int i = 0; i < MAX_STEPS && distanceAlong < leave && alpha < 0.985; i++) {
        vec3 position = uEye + ray * distanceAlong;
        float raw = smoothDensity(position);
        if (raw > uThreshold) {
            float density = (raw - uThreshold) / (1.0 - uThreshold);
            float stepAlpha = 1.0 - exp(-density * uOpacity * uStep);
            float heightShade = clamp((position.y - uBoxMin.y) / max(uBoxSize.y, 1.0), 0.0, 1.0);
            vec3 leaf = mix(vec3(0.10, 0.30, 0.13), vec3(0.34, 0.62, 0.24), 0.35 * density + 0.65 * heightShade);
            // How much of the density here belongs to the highlighted leaf sets. Each of the 8 voxels around the
            // sample counts by its own density, so a leaf set's styling reaches only where that set's leaves are,
            // and changes smoothly instead of in voxel-sized steps.
            float fade = 1.0;
            if (uLeafView == 3 || (uLeafView != 0 && uActiveMask != 0)) {
                // Smoothing spreads density a little past the voxels that hold it; out there nothing is highlighted.
                fade = uLeafView == 3 ? 1.0 : (uLeafView == 1 ? 0.0 : 0.15);
                vec3 corner = position - uBoxMin - 0.5;
                ivec3 base = ivec3(floor(corner));
                vec3 frac = corner - floor(corner);
                ivec3 last = ivec3(uBoxSize) - 1;
                vec3 tintSum = vec3(0.0);
                float tintWeight = 0.0;
                float fadeSum = 0.0;
                float total = 0.0;
                for (int c = 0; c < 8; c++) {
                    ivec3 offset = ivec3(c & 1, (c >> 1) & 1, (c >> 2) & 1);
                    ivec3 voxel = clamp(base + offset, ivec3(0), last);
                    vec3 w3 = mix(1.0 - frac, frac, vec3(offset));
                    float w = w3.x * w3.y * w3.z * texelFetch(uDensity, voxel, 0).r;
                    int owner = int(texelFetch(uOwner, voxel, 0).r);
                    if (w <= 0.0 || owner < 1) {
                        continue;
                    }
                    bool active = owner <= 32 && ((uActiveMask >> (owner - 1)) & 1) != 0;
                    float voxelFade = 1.0;
                    bool tinted = uLeafView == 3;
                    if (uLeafView != 3) {
                        tinted = active;
                        voxelFade = active ? 1.0 : (uLeafView == 1 ? 0.0 : 0.15);
                    }
                    total += w;
                    fadeSum += w * voxelFade;
                    if (tinted) {
                        tintSum += w * uOwnerColors[clamp(owner - 1, 0, 31)];
                        tintWeight += w;
                    }
                }
                if (total > 0.0) {
                    fade = fadeSum / total;
                    if (tintWeight > 0.0) {
                        leaf = mix(leaf, tintSum / tintWeight, 0.6 * tintWeight / total);
                    }
                }
            }
            stepAlpha *= fade;
            color += (1.0 - alpha) * stepAlpha * leaf;
            alpha += (1.0 - alpha) * stepAlpha;
        }
        distanceAlong += uStep;
    }
    if (alpha <= 0.002) {
        discard;
    }
    fragColor = vec4(color, alpha);
}
