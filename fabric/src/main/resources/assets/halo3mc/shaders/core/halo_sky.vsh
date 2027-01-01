#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

#ifndef HALO_ROUND
layout(location = 0) in vec3 Position;
#endif

layout(location = 0) out vec3 vWay;

#ifdef HALO_ROUND
void main() {
    vec2 at = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    vWay = vec3(at * 2.0 - 1.0, 0.0);
    gl_Position = vec4(at * 2.0 - 1.0, 0.0, 1.0);
}
#else
void main() {
    vWay = Position;
    gl_Position = ProjMat * ModelViewMat * vec4(Position * 64.0, 1.0);
#ifdef HALO_SPACE
    gl_Position.z = 2.0e-6 * gl_Position.w; // just before the sky of a map
#else
    gl_Position.z = 0.0; // farther than anything
#endif
}
#endif
