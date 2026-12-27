#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in float vFar;
layout(location = 1) flat in vec2 vOwn;

layout(location = 0) out vec4 fragColor;    // covered, how far down the light, how far the shadow goes, how dark it is

void main() {
    fragColor = vec4(1.0, vFar, vOwn.x, vOwn.y);
}
