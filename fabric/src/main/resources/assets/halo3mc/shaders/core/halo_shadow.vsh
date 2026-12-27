#version 330
#extension GL_ARB_separate_shader_objects : require

// A Halo model as the light sees it.

#include <halo3mc:halo_shadow.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Normal;
layout(location = 3) in vec4 Tangent;
layout(location = 4) in uvec4 Bones;
layout(location = 5) in vec4 Weights;
layout(location = 6) in vec4 Transfer;

layout(std140) uniform HaloThrower {
    ivec4 Thrower;    // its record, which picture
};

uniform samplerBuffer HaloScene;

layout(location = 0) out float vFar;
layout(location = 1) flat out vec2 vOwn;

void main() {
    vec4 head = texelFetch(HaloScene, Thrower.x + gl_InstanceIndex);    // first bone texel, reach, darkness
    vec4 r0 = vec4(0.0);
    vec4 r1 = vec4(0.0);
    vec4 r2 = vec4(0.0);
    for (int i = 0; i < 4; i++) {
        float w = Weights[i];
        if (w > 0.0) {
            int bone = int(head.x) + int(Bones[i]) * 3;
            r0 += texelFetch(HaloScene, bone) * w;
            r1 += texelFetch(HaloScene, bone + 1) * w;
            r2 += texelFetch(HaloScene, bone + 2) * w;
        }
    }
    vec4 p = vec4(Position, 1.0);
    vec3 at = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
    vec4 box = ShadowBox[Thrower.y];
    vFar = dot(at, ShadowAway.xyz);
    vOwn = head.yz;
    gl_Position = vec4((vec2(dot(at, ShadowRight.xyz), dot(at, ShadowUp.xyz)) - box.xy) * box.z, 0.5 - vFar / 1024.0, 1.0);
}
