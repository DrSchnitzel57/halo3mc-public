#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_skin.glsl>

// Somebody under active camouflage.

layout(std140) uniform HaloOwn {
    vec4 Hidden;    // first bone texel, how far
};

layout(location = 0) out vec3 vBend;    // the normal across and up the picture, how far off it is

void main() {
    vec3 at, n;
    skin(int(Hidden.x), at, n);
    vec4 seen = ModelViewMat * vec4(at, 1.0);
    vBend = vec3(normalize(mat3(ModelViewMat) * n).xy, length(seen.xyz));
    gl_Position = ProjMat * seen;
}
