#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) out vec2 texCoord;
layout(location = 1) out vec3 vWay;    // from the camera, one block ahead

void main() {
    texCoord = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    vec2 at = texCoord * 2.0 - 1.0;
#ifdef HALO_BEYOND
    gl_Position = vec4(at, 5.0e-7, 1.0); // behind the land and before the sky
#else
    gl_Position = vec4(at, 0.5, 1.0);
#endif
    // Wherever the picture is taken apart, a block ahead of the eye.
    vec4 view = vec4((at.x + ProjMat[2][0]) / ProjMat[0][0], (at.y + ProjMat[2][1]) / ProjMat[1][1], -1.0, 0.0);
    vWay = transpose(mat3(ModelViewMat)) * view.xyz;
}
