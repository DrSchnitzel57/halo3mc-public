#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <halo3mc:halo_material.glsl>
#include <halo3mc:halo_frame.glsl>

// Halo models: skinned here, many copies a draw. Records and bones both live in HaloScene.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Normal;
layout(location = 3) in vec4 Tangent;
layout(location = 4) in uvec4 Bones;
layout(location = 5) in vec4 Weights;
layout(location = 6) in vec4 Transfer;

uniform samplerBuffer HaloScene;
uniform sampler2D Sampler2;

layout(location = 0) out vec3 vPosition;
layout(location = 1) out vec2 vUv;
layout(location = 2) out vec3 vNormal;
layout(location = 3) out vec4 vTangent;
layout(location = 4) out vec4 vTransfer;      // open direction, openness
layout(location = 5) out vec3 vSkyLight;
layout(location = 6) out vec3 vBlockLight;
layout(location = 7) flat out vec4 vPaint0;   // rgb, fade
layout(location = 8) flat out vec4 vPaint1;   
layout(location = 9) flat out vec4 vPaint2;
layout(location = 10) flat out vec4 vPaint3;
layout(location = 11) out vec2 vFog;
#ifdef HALO_PROBE
layout(location = 12) flat out vec4 vProbe0;
layout(location = 13) flat out vec4 vProbe1;
layout(location = 14) flat out vec4 vProbe2;
layout(location = 15) flat out vec4 vProbe3;
#endif

void main() {
    int record = Draw.x + gl_InstanceIndex * 9;
    vec4 head = texelFetch(HaloScene, record);    // first bone texel, block light, sky light, fade
    int palette = int(head.x);

    vec4 r0 = vec4(0.0);
    vec4 r1 = vec4(0.0);
    vec4 r2 = vec4(0.0);
    for (int i = 0; i < 4; i++) {
        float w = Weights[i];
        if (w > 0.0) {
            int bone = palette + int(Bones[i]) * 3;
            r0 += texelFetch(HaloScene, bone) * w;
            r1 += texelFetch(HaloScene, bone + 1) * w;
            r2 += texelFetch(HaloScene, bone + 2) * w;
        }
    }
    vec4 p = vec4(Position, 1.0);
    vec3 at = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
    mat3 turn = transpose(mat3(r0.xyz, r1.xyz, r2.xyz));
    vec3 n = normalize(turn * Normal.xyz);
    vec3 t = turn * Tangent.xyz;
    vec3 open = turn * Transfer.xyz;
    float size = max(length(turn[1]), 1e-4);

    vPosition = at;
    vUv = UV0;
    vNormal = n;
    vTangent = vec4(normalize(t), Tangent.w < 0.0 ? -1.0 : 1.0);
    vTransfer = vec4(open / size, Transfer.w);

    ivec2 light = ivec2(head.yz + 0.5);
    vec3 both = sample_lightmap(Sampler2, light).rgb;
    vec3 lamp = sample_lightmap(Sampler2, ivec2(light.x, 0)).rgb;
    both = pow(both, vec3(2.2));
    lamp = pow(lamp, vec3(2.2));
    vBlockLight = head.y < 0.0 ? vec3(0.0) : lamp; // below 0: somebody in a scene with its own light
    vSkyLight = max(both - lamp, vec3(0.0));
#ifdef HALO_PROBE
    // In one of Halo's maps the light is Bungie's; only lamps are Minecraft's.
    vSkyLight = vec3(1.0);
    vProbe0 = texelFetch(HaloScene, record + 5);
    vProbe1 = texelFetch(HaloScene, record + 6);
    vProbe2 = texelFetch(HaloScene, record + 7);
    vProbe3 = texelFetch(HaloScene, record + 8);
#endif

    vPaint0 = vec4(texelFetch(HaloScene, record + 1).rgb, head.w);
    vPaint1 = texelFetch(HaloScene, record + 2);
    vPaint2 = texelFetch(HaloScene, record + 3);
    vPaint3 = texelFetch(HaloScene, record + 4);
    vFog = vec2(fog_spherical_distance(at), fog_cylindrical_distance(at));
    gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
}
