#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Ground; // colour; how many trees
layout(location = 2) in vec4 Trees;  // colour; whether it is water
layout(location = 3) in vec4 Normal; // w: snow

layout(location = 0) out vec3 vFrom; // from the camera
layout(location = 1) out vec4 vGround;
layout(location = 2) out vec4 vTrees;
layout(location = 3) out vec4 vNormal;

void main() {
    vFrom = Position + ColorModulator.xyz;
    vGround = Ground;
    vTrees = Trees;
    vNormal = Normal;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position.z = 0.5; // however far it is, it is before the end of the world
}
