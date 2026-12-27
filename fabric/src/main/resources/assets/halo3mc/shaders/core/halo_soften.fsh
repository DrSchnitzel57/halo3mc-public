#version 330
#extension GL_ARB_separate_shader_objects : require

// Half as big and softer.

uniform sampler2D Picture;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 s = 1.0 / vec2(textureSize(Picture, 0));
    vec4 c = texture(Picture, texCoord) * 4.0;
    c += 2.0 * (texture(Picture, texCoord + vec2(-2.0 * s.x, 0.0)) + texture(Picture, texCoord + vec2(2.0 * s.x, 0.0))
            + texture(Picture, texCoord + vec2(0.0, -2.0 * s.y)) + texture(Picture, texCoord + vec2(0.0, 2.0 * s.y)));
    c += texture(Picture, texCoord + vec2(-2.0, -2.0) * s) + texture(Picture, texCoord + vec2(2.0, -2.0) * s)
            + texture(Picture, texCoord + vec2(-2.0, 2.0) * s) + texture(Picture, texCoord + vec2(2.0, 2.0) * s);
    fragColor = c / 16.0;
}
