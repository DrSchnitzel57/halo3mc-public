#version 330
#extension GL_ARB_separate_shader_objects : require

#include <halo3mc:halo_shimmer.glsl>

// The plasma of a shield that has been hit: shield_impact.hlsl of Halo 3.

uniform sampler2D NoiseOne;
uniform sampler2D NoiseTwo;

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 fragGlow;

void main() {
    float time = Noise.y * Noise.z;
    float one = texture(NoiseOne, (vUv + time / vec2(12.0, 13.0)) * Noise.x).r;
    float two = texture(NoiseTwo, (vUv - time / vec2(11.0, 17.0)) * Noise.x).r;
    float base = 1.0 - abs(one - two);
    float sharp = max(0.0, (pow(base, PlasmaOne.x) - PlasmaOne.z) * PlasmaOne.y);
    float wide = max(0.0, (pow(base, PlasmaTwo.x) - PlasmaTwo.z) * PlasmaTwo.y);
    float rest = 1.0 - min(1.0, sharp + wide);
    vec3 light = Shield.z * (sharp * HitOne.rgb + wide * HitTwo.rgb + rest * HitRest.rgb)
            + Shield.w * (sharp * OverOne.rgb + wide * OverTwo.rgb + rest * OverRest.rgb);
    fragColor = vec4(sqrt(light), 1.0);
    fragGlow = vec4(max(min(light, vec3(4.0)) - 0.7, vec3(0.0)), 1.0);
}
