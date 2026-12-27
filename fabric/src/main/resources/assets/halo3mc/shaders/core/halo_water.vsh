#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_water.glsl>

// Halo's rivers and seas.

uniform sampler2D ShapeMap;

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec2 Whole;
layout(location = 3) in vec2 Local;      // how big its waves are, how deep it is, in blocks
layout(location = 4) in vec4 Normal;
layout(location = 5) in vec4 Tangent;
layout(location = 6) in vec2 Map;

layout(location = 0) out vec3 vPosition;
layout(location = 1) out vec4 vUv;
layout(location = 2) out vec3 vNormal;
layout(location = 3) out vec3 vTangent;
layout(location = 4) out vec4 vWave;     // steepness of both sets, how high they lift it, and the highest there is
layout(location = 5) out vec2 vDeep;     // depth, and how much smoother waves are this far off
layout(location = 11) out vec2 vFog;
layout(location = 12) out vec2 vMap;
layout(location = 16) flat out int vKind;

void main() {
    vec3 at = Position + Origin.xyz;
    vec3 n = normalize(Normal.xyz);
    vec3 t = normalize(Tangent.xyz - n * dot(Tangent.xyz, n));
    float far = length(at) / WU;
    float smooth_ = max(far / max(Rise.w, 0.01), 1.0);
    vec2 size = vec2(1.0);
    if (More.x == 1) {
        size = textureLod(ShapeMap, Whole, 0.0).xy;
        size = (Kind.w & 4) != 0 ? pow(size, vec2(2.2)) : size;
    } else if (More.x == 2) {
        size.x = clamp(Local.y / WU / max(Fine.z, 0.001), 0.0, 1.0);
    }
    float big = More.z != 0 ? Local.x / WU * Rise.z / sqrt(max(WavePlace.x * WavePlace.y, 1e-4)) : 0.0;
    vPosition = at;
    vUv = vec4(UV0, Whole);
    vNormal = n;
    vTangent = t;
    vWave = vec4(More.z != 0 ? sqrt(max(size.x * vec2(Heights.x, Heights.y), 0.0)) : vec2(0.0), big * size.x * 10.0, 0.5 * big * (Heights.x + Heights.y) * 10.0);
    vDeep = vec2(Local.y / WU, smooth_);
    vFog = vec2(fog_spherical_distance(at), fog_cylindrical_distance(at));
    vMap = Map;
    vKind = 0;
    gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
}
