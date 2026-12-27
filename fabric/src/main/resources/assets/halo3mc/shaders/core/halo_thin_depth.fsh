#version 330
#extension GL_ARB_separate_shader_objects : require

// The world's depth for the coarser picture, one of each four.

uniform sampler2D SceneDepth;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 fragGlow;

void main() {
    ivec2 at = min(ivec2(gl_FragCoord.xy) * 2 + 1, textureSize(SceneDepth, 0) - 1);
    gl_FragDepth = texelFetch(SceneDepth, at, 0).r;
    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    fragGlow = vec4(0.0, 0.0, 0.0, 1.0);
}
