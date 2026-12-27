#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_skin.glsl>
#include <halo3mc:halo_shimmer.glsl>

layout(location = 0) out vec2 vUv;

void main() {
    vec3 at, n;
    skin(int(Shield.x), at, n);
    vUv = UV0;
    gl_Position = ProjMat * ModelViewMat * vec4(at + n * Shield.y, 1.0);
}
