#version 330
#extension GL_ARB_separate_shader_objects : require

// The picture where hot air, shock waves and shields have moved it: displacement.hlsl of Halo 3.

uniform sampler2D Picture;
uniform sampler2D Bends;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 moved = texture(Bends, texCoord).xy;
    if (dot(moved, moved) < 1e-9) {
        discard;
    }
    fragColor = vec4(texture(Picture, texCoord + moved).rgb, 1.0);
}
