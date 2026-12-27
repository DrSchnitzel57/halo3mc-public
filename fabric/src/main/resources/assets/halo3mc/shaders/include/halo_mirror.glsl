#ifndef HALO_MIRROR_GLSL
#define HALO_MIRROR_GLSL

// What was seen all around some places of a level, folded onto squares on one sheet. Written by MapMirrors.
layout(std140) uniform HaloMirrors {
    vec4 Sheet;          // squares across, squares down (0: there are none), how wide a rim is, last level
    vec4 MirrorLow;      // where the cells begin; w: how wide one is
    vec4 MirrorCells;    // how many of them; w: how much farther away above and below count as
    vec4 MirrorPlace[64];
};

uniform sampler2D Mirrors;
uniform isamplerBuffer Nearest;    // the four nearest to each cell

vec3 mirrorAt(int which, vec2 at, float lod) {
    vec2 square = vec2(which % int(Sheet.x), which / int(Sheet.x));
    return textureLod(Mirrors, (square + Sheet.z + at * (1.0 - 2.0 * Sheet.z)) / Sheet.xy, lod).rgb;
}

// What a mirror at p (from the map's zero) shows along r, over the middle light there; below zero where nothing is known.
vec3 around(vec3 p, vec3 r, float lod) {
    if (Sheet.y < 0.5) {
        return vec3(-1.0);
    }
    vec3 cell = clamp(floor((p - MirrorLow.xyz) / MirrorLow.w), vec3(0.0), MirrorCells.xyz - 1.0);
    int four = texelFetch(Nearest, int((cell.y * MirrorCells.z + cell.z) * MirrorCells.x + cell.x)).r;
    ivec4 which = ivec4(four, four >> 8, four >> 16, four >> 24) & 255;
    vec4 far;
    for (int i = 0; i < 4; i++) {
        far[i] = length((MirrorPlace[which[i]].xyz - p) * vec3(1.0, MirrorCells.w, 1.0));
    }
    // The farthest of the four counts for nothing, so that nothing jumps when another takes its place.
    float most = max(max(far.x, far.y), max(far.z, far.w));
    vec4 share = (vec4(most) - far) / (far + 1.0);
    share *= share;
    float all = share.x + share.y + share.z + share.w;
    share = all > 1e-6 ? share / all : vec4(1.0, 0.0, 0.0, 0.0);
    r /= abs(r.x) + abs(r.y) + abs(r.z);
    vec2 at = (r.y >= 0.0 ? r.xz : (1.0 - abs(r.zx)) * vec2(r.x >= 0.0 ? 1.0 : -1.0, r.z >= 0.0 ? 1.0 : -1.0)) * 0.5 + 0.5;
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        if (share[i] > 0.01) {
            sum += mirrorAt(which[i], at, lod) * share[i];
        }
    }
    return sum;
}

#endif
