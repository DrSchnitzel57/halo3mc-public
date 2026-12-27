#version 330
#extension GL_ARB_separate_shader_objects : require

#ifndef HALO_DEPTH
#include <minecraft:fog.glsl>
#endif
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_probe.glsl>

// The ground and walls of one of Halo's levels, where they stand.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Normal;
layout(location = 3) in vec4 Tangent;
layout(location = 4) in vec2 Map;

// Drawn twice: how far off it is first, then how it looks, and both have to come out the same.
invariant gl_Position;

#ifdef HALO_DEPTH
#ifdef HALO_CUT
layout(location = 0) out vec3 vPosition;
layout(location = 2) out vec3 vNormal;
layout(location = 16) flat out int vKind;
#endif
#else
#ifdef HALO_LIT
uniform samplerBuffer Lights;    // four texels for each of the first corners
layout(location = 12) out vec4 vProbe0;
layout(location = 13) out vec4 vProbe1;
layout(location = 14) out vec4 vProbe2;
layout(location = 15) out vec4 vProbe3;
#else
layout(location = 12) out vec2 vMap;
#endif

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
layout(location = 16) flat out int vKind;

#endif

void main() {
    vec3 at = Position + Origin.xyz;
#if !defined(HALO_DEPTH) || defined(HALO_CUT)
    vPosition = at;
    vNormal = Normal.xyz;
    // OpenGL hands these shorts over as they are, though they are said to be brought down to one.
    vKind = int(floor((Normal.w > 0.9 ? Normal.w : Normal.w * 32767.0) + 0.5));
#endif
#ifndef HALO_DEPTH
    vUv = UV0;
    vTangent = vec4(Tangent.xyz, Tangent.w < 0.0 ? -1.0 : 1.0);
    vTransfer = vec4(Normal.xyz, 1.0);
    vSkyLight = vec3(1.0);
    vBlockLight = vec3(0.0);
    vPaint0 = vec4(1.0);
    vPaint1 = vec4(1.0, 1.0, 1.0, 0.0);
    vPaint2 = vec4(1.0);
    vPaint3 = vec4(1.0);
    vFog = vec2(fog_spherical_distance(at), fog_cylindrical_distance(at));
#ifdef HALO_LIT
    int first = gl_VertexIndex * 4;
    vProbe0 = texelFetch(Lights, first);
    vProbe1 = texelFetch(Lights, first + 1);
    vProbe2 = texelFetch(Lights, first + 2);
    vProbe3 = texelFetch(Lights, first + 3);
#else
    vMap = Map;
#endif
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
}
