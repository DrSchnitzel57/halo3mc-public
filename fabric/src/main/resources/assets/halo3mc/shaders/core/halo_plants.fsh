#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_shown.glsl>

uniform sampler2D Picture;

layout(location = 0) in vec2 vUv;
layout(location = 1) in vec4 vLight;
layout(location = 2) in vec3 vHaze;
layout(location = 3) in vec2 vFog;
layout(location = 4) flat in float vSeen;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 c = texture(Picture, vUv);
    if (c.a * vLight.w < 0.3) {
        discard;
    }
    vec3 colour = shown((vSeen > 0.5 ? pow(c.rgb, vec3(2.2)) : c.rgb) * vLight.rgb + vHaze);
    float fog = total_fog_value(vFog.x, vFog.y, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a;
    fragColor = vec4(mix(colour, FogColor.rgb, fog), LIT);
}
