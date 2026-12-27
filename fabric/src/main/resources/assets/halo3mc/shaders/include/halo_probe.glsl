#ifndef HALO_PROBE_GLSL
#define HALO_PROBE_GLSL

// The light Bungie gave a level: for every spot of it what comes from all around (a constant and a linear term for each
// colour) and the brightest light there, which way it comes from being told by the linear terms. Written by MapLook.
layout(std140) uniform HaloMap {
    vec4 Origin;     // from the camera to the map's zero; w: how much light the eye lets in
    vec4 Cut;        // the map's box of blocks: low corner; w: 1 when some of it is gone
    vec4 CutSize;    // words in a row, rows in a layer, layers, words before the fixtures
    vec4 HazeSun;    // towards the sun; w: haze starts so far off
    vec4 HazeColour; // light of the sun in the haze; w: haze ends so far off, below zero for none
    vec4 HazeThin;   // what thin air swallows; w: how high it reaches
    vec4 HazeThick;  // what thick air swallows; w: how high it reaches
    vec4 HazeShape;  // brightness of thin and thick air, how much thick air shines forward, level of the ground
};

#ifdef HALO_FRAGMENT
#ifdef HALO_DEPTH
#elif defined(HALO_OWN)
// One light for all of a creature or a thing.
layout(location = 12) flat in vec4 vProbe0;
layout(location = 13) flat in vec4 vProbe1;
layout(location = 14) flat in vec4 vProbe2;
layout(location = 15) flat in vec4 vProbe3;
#elif defined(HALO_LIT)
layout(location = 12) in vec4 vProbe0;
layout(location = 13) in vec4 vProbe1;
layout(location = 14) in vec4 vProbe2;
layout(location = 15) in vec4 vProbe3;
#else
layout(location = 12) in vec2 vMap;
uniform sampler2D Probes;    // four pictures in one: quarters
#endif

#if !defined(HALO_OWN) && !defined(HALO_WHOLE)
uniform isamplerBuffer Gone;     // blocks of the map that are no longer what they were, a bit each, then its fixtures
layout(location = 16) flat in int vKind;    // 0 goes with the block it is in, 1 lies on a block, above that a fixture's number + 2

// Whether what this belongs to has been taken away. p: from the map's zero, n: the face's normal
bool gone(vec3 p, vec3 n) {
    if (Cut.w < 0.5) {
        return false;
    }
    if (vKind > 1) {
        int bits = texelFetch(Gone, int(CutSize.w) + (vKind - 2 >> 5)).r;
        return (bits >> (vKind - 2 & 31) & 1) != 0;
    }
    p -= n * (vKind == 1 ? 0.04 : 0.02);
    ivec3 cell = ivec3(floor(p - Cut.xyz));
    ivec3 size = ivec3(CutSize.xyz);
    if (any(lessThan(cell, ivec3(0))) || cell.x >= size.x * 32 || cell.z >= size.y || cell.y >= size.z) {
        return false;
    }
    int bits = texelFetch(Gone, (cell.x >> 5) + size.x * (cell.z + size.y * cell.y)).r;
    return (bits >> (cell.x & 31) & 1) != 0;
}
#endif

#if !defined(HALO_OWN) && !defined(HALO_WHOLE) && !defined(HALO_DEPTH)
// Blocks stand out of what was smooth. A side of one that looks away from the light which fell there is in the shade of a
// step, not in the dark. toLight: how much the side faces the light
float stepped(float toLight) {
    return vKind == 1 ? 0.3 * (1.0 - smoothstep(-0.1, 0.1, toLight)) : 0.0;
}
#endif

#ifndef HALO_DEPTH
vec3 probeAll;
vec3 probeRed;
vec3 probeGreen;
vec3 probeBlue;
vec3 brightest;         // towards the brightest light
vec3 brightestLight;

void readProbe() {
#if defined(HALO_LIT) || defined(HALO_OWN)
    vec4 a = vProbe0;
    vec4 b = vProbe1;
    vec4 c = vProbe2;
    vec4 d = vProbe3;
#else
    vec2 at = clamp(vMap, 0.0006, 0.9994) * 0.5;
    vec4 a = texture(Probes, at);
    vec4 b = texture(Probes, at + vec2(0.5, 0.0));
    vec4 c = texture(Probes, at + vec2(0.0, 0.5));
    vec4 d = texture(Probes, at + vec2(0.5, 0.5));
#endif
    probeAll = a.rgb;
    probeRed = b.xyz;
    probeGreen = c.xyz;
    probeBlue = d.xyz;
    brightestLight = max(vec3(a.w, b.w, c.w), vec3(0.0));
    vec3 way = probeRed * 0.212656 + probeGreen * 0.715158 + probeBlue * 0.0721856;
    brightest = dot(way, way) > 1e-10 ? normalize(way) : vec3(0.0, 1.0, 0.0);
    // The rest is what is left without it.
    probeAll -= 0.2820948 * brightestLight;
    probeRed -= 0.4886025 * brightest * brightestLight.r;
    probeGreen -= 0.4886025 * brightest * brightestLight.g;
    probeBlue -= 0.4886025 * brightest * brightestLight.b;
}

// What falls on a surface facing n from all around, without the brightest light.
vec3 probeOn(vec3 n) {
    vec3 lean = vec3(dot(n, probeRed), dot(n, probeGreen), dot(n, probeBlue));
    return max((0.886227 * probeAll + 1.023328 * lean) / 3.14159265, vec3(0.0));
}

// What is seen looking along r, smoothly.
vec3 probeAlong(vec3 r) {
    vec3 lean = vec3(dot(r, probeRed), dot(r, probeGreen), dot(r, probeBlue));
    return max(0.2820948 * probeAll + 0.4886025 * lean, vec3(0.0));
}
#endif
#endif

// The haze of a level: thin air that scatters all ways and thick air near the ground that shines around the sun.
void haze(vec3 at, out vec3 left, out vec3 added) {
    left = vec3(1.0);
    added = vec3(0.0);
    if (HazeColour.w <= 0.0) {
        return;
    }
    float far = length(at);
    vec3 way = at / max(far, 1e-3);
    float along = clamp(far + HazeSun.w, 0.0, HazeColour.w);
    float eye = max(-Origin.y - HazeShape.w, 0.0);
    float there = max(at.y - Origin.y - HazeShape.w, 0.0);
    float rise = eye - there;
    float thick;
    float thin;
    if (abs(rise) > 0.1) {
        thick = -(exp(-eye / HazeThick.w) - exp(-there / HazeThick.w)) * along * HazeThick.w / rise;
        thin = -(exp(-eye / HazeThin.w) - exp(-there / HazeThin.w)) * along * HazeThin.w / rise;
    } else {
        thick = exp(-eye / HazeThick.w) * along;
        thin = exp(-eye / HazeThin.w) * along;
    }
    left = exp(-(HazeThin.rgb * thin + HazeThick.rgb * thick));
    float c = dot(way, HazeSun.xyz);
    float g = HazeShape.z;
    vec3 total = HazeThin.rgb + HazeThick.rgb;
    vec3 shine = HazeThin.rgb * HazeShape.x * (1.0 + c * c)
            + HazeThick.rgb * HazeShape.y * (1.0 - g * g) * pow(max(1.0 + g * g - 2.0 * g * c, 1e-4), -1.5);
    added = HazeColour.rgb * shine / max(total, vec3(1e-9)) * (1.0 - left);
}

#endif
