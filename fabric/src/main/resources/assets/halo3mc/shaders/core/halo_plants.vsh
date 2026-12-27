#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_probe.glsl>

// Halo's decorators: one light for all of a plant, wind that comes in gusts, thinner the farther away.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Light;     // w: how far the wind moves it
layout(location = 3) in vec4 Root;      // from here to where it stands

layout(std140) uniform HaloPlants {
    vec4 Fade;      // starts to thin out, is gone, whether its picture is as seen, seconds
    vec4 Wind;      // which way, how far the gusts have come, how many of them in a block
    vec4 Blow;      // leans all the time, leans in gusts, trembles
};

uniform isamplerBuffer Gone;

layout(location = 0) out vec2 vUv;
layout(location = 1) out vec4 vLight;   // w: how much of it is still there
layout(location = 2) out vec3 vHaze;
layout(location = 3) out vec2 vFog;
layout(location = 4) flat out float vSeen;

bool gone(vec3 p) {
    if (Cut.w < 0.5) {
        return false;
    }
    ivec3 cell = ivec3(floor(p - Cut.xyz));
    ivec3 size = ivec3(CutSize.xyz);
    if (any(lessThan(cell, ivec3(0))) || cell.x >= size.x * 32 || cell.z >= size.y || cell.y >= size.z) {
        return false;
    }
    int bits = texelFetch(Gone, (cell.x >> 5) + size.x * (cell.z + size.y * cell.y)).r;
    return (bits >> (cell.x & 31) & 1) != 0;
}

vec2 hash(vec2 p) {
    p = vec2(dot(p, vec2(127.1, 311.7)), dot(p, vec2(269.5, 183.3)));
    return fract(sin(p) * 43758.547) * 2.0 - 1.0;
}

// Two smooth random numbers between -1 and 1 for every place.
vec2 gust(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

void main() {
    vec3 root = Position + Root.xyz;
    float far = length(root + Origin.xyz);
    float there = clamp((Fade.y - far) / max(Fade.y - Fade.x, 0.01), 0.0, 1.0);
    vUv = UV0;
    vSeen = Fade.z;
    if (there < 0.3 || gone(root)) {
        vLight = vec4(0.0);
        vHaze = vec3(0.0);
        vFog = vec2(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    vec3 at = Position + Origin.xyz;
    if (Light.w > 0.0) {
        vec2 blown = Wind.xy * Blow.x + gust(root.xz * Wind.w * 6.0 - Wind.xy * Wind.z * 6.0) * Blow.y
                + sin(Fade.w * vec2(7.3, 6.1) + root.xz * vec2(1.7, 2.3)) * Blow.z;
        vec2 moved = blown * Light.w;
        float high = max(-Root.y, 0.0);
        at.xz += moved;
        at.y -= high - sqrt(max(high * high - dot(moved, moved), high * high * 0.25));
    }
    vec3 light = Light.rgb * Origin.w;
    for (int i = 0; i < min(LampCount.x, 16); i++) {
        vec3 to = LampPlace[i].xyz - at;
        float far = length(to);
        if (far < LampPlace[i].w) {
            light += LampColour[i].rgb * beamed(i, to, far) * 0.6;
        }
    }
    vec3 left;
    vec3 added;
    haze(at, left, added);
    vLight = vec4(light * left, there);
    vHaze = added * Origin.w;
    vFog = vec2(fog_spherical_distance(at), fog_cylindrical_distance(at));
    gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
}
