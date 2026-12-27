#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:projection.glsl>
#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_shown.glsl>

// Halo's patchy fog: sheets of mist one behind the other. Theirs hang in front of the camera; these are cut through one
// cloud that stays where it is, so that nothing swims when the camera turns.

layout(std140) uniform HaloMist {
    vec4 Sheets;    // pictures in a block, blocks from sheet to sheet, how fast one thickens, what it swallows
    vec4 Lies;      // up to where it is whole, how it thins out above, where the first sheet hangs, from 0 to 1
    vec4 Drift;
};

uniform sampler2D Behind;
uniform sampler2D SceneDepth;
uniform sampler2D Patches;

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec3 vWay;

layout(location = 0) out vec4 fragColor;

const int SHEETS = 8;

float patches(vec3 p, vec2 dx, vec2 dy) {
    p = (p + Drift.xyz) * Sheets.x;
    vec2 at = vec2(p.x * 0.8 + p.z * 0.6 + p.y * 0.23, p.y * 0.85 + (p.x * 0.6 - p.z * 0.8) * 0.45);
    float v = textureGrad(Patches, at, dx, dy).r;
    return v * v;
}

void main() {
    vec4 there = texture(Behind, texCoord);
    float depth = texture(SceneDepth, texCoord).r;
    float scene = depth <= 5.0e-7 ? 1.0e6 : ProjMat[3][2] / (depth + ProjMat[2][2]);
    vec3 eye = -Origin.xyz;
    vec3 ahead = normalize(vWay);
    float apart = Sheets.y;
    float first = Lies.z;
    float swallowed = 0.0;
    for (int i = 0; i < SHEETS; i++) {
        float far = (float(i) + first) * apart;
        float before = scene - far;
        if (before <= 0.0) {
            break;
        }
        float full = clamp(1.0 - exp(-before * Sheets.z), 0.0, 1.0);
        if (i == 0) {
            full *= first;
        } else if (i == SHEETS - 1) {
            full *= 1.0 - first;
        }
        vec3 p = eye + vWay * far;
        full *= min(1.0, exp(Lies.y * (Lies.x - p.y)));
        float fine = far * Sheets.x * 0.002;
        swallowed += full * patches(p, vec2(fine, 0.0), vec2(0.0, fine));
    }
    float gone = 1.0 - exp(-Sheets.w * swallowed);
    float g = HazeShape.z;
    vec3 shine = HazeColour.rgb * HazeShape.y * (1.0 - g * g) * pow(max(1.0 + g * g - 2.0 * g * dot(ahead, HazeSun.xyz), 1e-4), -1.5);
    // Back to amounts of light, through the mist, and to a picture again.
    vec3 want = min(pow(there.rgb, vec3(2.2)), vec3(0.985));
    vec3 light = want;
    for (int i = 0; i < 4; i++) {
        light -= (light * (1.0041494 - 0.15 * light * light) - want) / max(1.0041494 - 0.45 * light * light, vec3(0.06));
    }
    fragColor = vec4(shown(light * (1.0 - gone) + shine * Origin.w * gone), there.a);
}
