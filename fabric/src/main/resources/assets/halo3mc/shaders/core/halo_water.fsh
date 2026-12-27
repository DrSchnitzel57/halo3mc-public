#version 330
#extension GL_ARB_separate_shader_objects : require

#define HALO_FRAGMENT
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <halo3mc:halo_shown.glsl>
#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_water.glsl>

// Halo's rivers and seas: murky with depth, mirroring what is around them, white where waves break and at the shore.

uniform sampler2D SlopeSheet;
uniform sampler2D RiseSheet;
uniform sampler2D ColourMap;
uniform sampler2D ShapeMap;
uniform sampler2D FoamMap;
uniform sampler2D FoamFineMap;
uniform samplerCube Surroundings;

layout(location = 0) in vec3 vPosition;
layout(location = 1) in vec4 vUv;
layout(location = 2) in vec3 vNormal;
layout(location = 3) in vec3 vTangent;
layout(location = 4) in vec4 vWave;
layout(location = 5) in vec2 vDeep;
layout(location = 11) in vec2 vFog;

layout(location = 0) out vec4 fragColor;

vec4 seen(vec4 c, int bit) {
    return (Kind.w & (1 << bit)) != 0 ? vec4(pow(max(c.rgb, vec3(0.0)), vec3(2.2)), c.a) : c;
}

vec2 slope(vec2 at, float time, float blur) {
    return (wave(SlopeSheet, at, time, dFdx(at) * blur, dFdy(at) * blur).xy - 0.5) * Slopes.xy;
}

void main() {
    readProbe();
    float exposure = Origin.w;
    vec3 toEye = -vPosition;
    float far = length(toEye);
    toEye /= max(far, 1e-3);
    far /= WU;
    vec3 n = normalize(vNormal);
    vec3 t = normalize(vTangent - n * dot(vTangent, n));
    vec3 s = cross(n, t);

    vec2 lean = vec2(0.0);
    if (More.z != 0) {
        vec2 big = slope(vUv.xy * WavePlace.xy + WavePlace.zw, Heights.z, 1.0);
        vec2 other = slope(vUv.xy * SlopePlace.xy + SlopePlace.zw, Heights.w, 1.0);
        vec2 fine = slope(vUv.xy * WavePlace.xy * Fine.xy + WavePlace.zw, Heights.z * Slopes.w, 2.0);
        lean = (big * vWave.x + other * vWave.y + fine * Slopes.z) / max(vDeep.y, 1.0);
    }
    vec3 normal = normalize(t * lean.x + s * lean.y + n);

    vec3 lit = clamp(probeAll + 0.2820948 * brightestLight, vec3(0.0), vec3(1.0));
    vec4 painted = seen(texture(ColourMap, vUv.zw), 1);
    vec3 water = (Kind.x != 0 ? painted.rgb * Colour.w : Colour.rgb) * lit;

    // How much of the bed is seen: less with every length of water in front of it.
    float down = max(toEye.y, 0.08);
    float through = mix(vDeep.x / down, vDeep.x, Murk.z);
    float bed = exp(-Murk.x * max(through, 0.0)) * clamp(1.0 - far / max(Murk.y, 0.01), 0.0, 1.0);
    vec3 colour = water * (1.0 - bed);

    vec3 mirrored = vec3(0.0);
    if (More.y != 0) {
        vec3 r = reflect(-toEye, normal);
        r.y = abs(r.y);
        vec4 around = seen(texture(Surroundings, vec3(-r.z, -r.x, r.y)), 5);
        vec3 sun = clamp(lit - Shine.z, vec3(0.0), vec3(1.0));
        mirrored = around.rgb * (max(around.a - Shine.y, 0.0) * dot(sun, sun) + min(around.a, Shine.y)) * Shine.x;
    }
    float edge = Shine.w + (1.0 - Shine.w) * pow(1.0 - clamp(dot(toEye, normal), 0.0, 1.0), 2.5);
    colour = mix(colour, mirrored, edge);
    bed *= 1.0 - edge;
    colour += Glow.rgb * clamp(normal.y, 0.0, 1.0) * lit;

    if (Kind.y != 0) {
        float shore = Kind.y == 1 ? painted.a : clamp(vDeep.x / max(Fine.w, 0.001), 0.0, 1.0);
        colour *= shore;
        bed = 1.0 - shore + bed * shore;
    }

    float foam = 0.0;
    if ((Kind.z & 1) != 0) {
        // How high the two sets of waves lift it here.
        vec2 a = vUv.xy * WavePlace.xy + WavePlace.zw;
        vec2 b = vUv.xy * SlopePlace.xy + SlopePlace.zw;
        float up = (wave(RiseSheet, a, Heights.z, dFdx(a), dFdy(a)).z - 0.5) * Heights.x
                + (wave(RiseSheet, b, Heights.w, dFdx(b), dFdy(b)).z - 0.5) * Heights.y;
        foam = pow(clamp((up * vWave.z - FoamHow.x) / clamp(vWave.w - FoamHow.x, 0.001, 1.0), 0.0, 1.0), max(FoamHow.y, 0.01));
    }
    if ((Kind.z & 2) != 0) {
        foam = max(foam, seen(texture(ShapeMap, vUv.zw), 2).b);
    }
    if (foam > 0.002) {
        vec4 white = seen(texture(FoamMap, vUv.xy * FoamPlace.xy + FoamPlace.zw), 3) * seen(texture(FoamFineMap, vUv.xy * FoamFinePlace.xy + FoamFinePlace.zw), 4);
        foam *= white.a;
        colour = mix(colour, white.rgb * lit, foam);
        bed *= 1.0 - foam;
    }

    vec3 left;
    vec3 added;
    haze(vPosition, left, added);
    float cover = clamp(1.0 - bed, 0.0, 1.0);
    colour = colour * left + added * cover;
    vec3 out_ = shown(colour / max(cover, 0.004) * exposure);
    float fog = total_fog_value(vFog.x, vFog.y, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a;
    fragColor = vec4(mix(out_, FogColor.rgb, fog) * cover, cover);
}
