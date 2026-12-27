#version 330
#extension GL_ARB_separate_shader_objects : require

// Lays the spread glow over the finished picture.

layout(std140) uniform HaloSpread {
    vec4 Step;
};

uniform sampler2D Picture;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 s = Step.xy;
    vec3 c = texture(Picture, texCoord + vec2(-s.x, -s.y) * 0.5).rgb + texture(Picture, texCoord + vec2(s.x, -s.y) * 0.5).rgb
            + texture(Picture, texCoord + vec2(-s.x, s.y) * 0.5).rgb + texture(Picture, texCoord + vec2(s.x, s.y) * 0.5).rgb;
    c *= 0.25 * 0.28;
    c = 1.0 - exp(-c);
    fragColor = vec4(sqrt(c), 1.0);
}
