#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <halo3mc:halo_blocks.glsl>

// Halo blocks as they stand in a world, in the light Minecraft has there.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Normal;
layout(location = 3) in vec4 Tangent;
layout(location = 4) in vec4 Light;      // lamps, sky, how open it is, whether one sees where a block ends

uniform sampler2D Sampler2;

layout(location = 0) out vec3 vPosition;
layout(location = 1) out vec2 vUv;
layout(location = 2) out vec3 vNormal;
layout(location = 3) out vec4 vTangent;
layout(location = 4) out vec4 vTransfer;
layout(location = 5) out vec3 vSkyLight;
layout(location = 6) out vec3 vBlockLight;
layout(location = 7) flat out vec4 vPaint0;
layout(location = 8) flat out vec4 vPaint1;
layout(location = 9) flat out vec4 vPaint2;
layout(location = 10) flat out vec4 vPaint3;
layout(location = 11) out vec2 vFog;
layout(location = 12) flat out float vEdged;

void main() {
    vec3 at = Position + Origin.xyz;
    vPosition = at;
    vUv = UV0;
    vNormal = Normal.xyz;
    vTangent = vec4(Tangent.xyz, Tangent.w < 0.0 ? -1.0 : 1.0);
    vTransfer = vec4(Normal.xyz, Light.z);
    ivec2 light = ivec2(Light.xy * 255.0 + 0.5);
    vec3 both = pow(sample_lightmap(Sampler2, light).rgb, vec3(2.2));
    vec3 lamp = pow(sample_lightmap(Sampler2, ivec2(light.x, 0)).rgb, vec3(2.2));
    vBlockLight = lamp;
    vSkyLight = max(both - lamp, vec3(0.0));
    vPaint0 = vec4(1.0);
    vPaint1 = vec4(1.0, 1.0, 1.0, 0.0);
    vPaint2 = vec4(1.0);
    vPaint3 = vec4(1.0);
    vEdged = Light.w;
    vFog = vec2(fog_spherical_distance(at), fog_cylindrical_distance(at));
    gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
}
