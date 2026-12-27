#version 330
#extension GL_ARB_separate_shader_objects : require

// Softens the bright parts of the picture, going down to smaller copies and back up.

layout(std140) uniform HaloSpread {
    vec4 Step;    // one texel of the source, 1 when going up
};

uniform sampler2D Picture;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 s = Step.xy;
    vec3 c;
    if (Step.z < 0.5) {
        c = texture(Picture, texCoord).rgb * 4.0;
        c += texture(Picture, texCoord + vec2(-s.x, -s.y)).rgb;
        c += texture(Picture, texCoord + vec2(s.x, -s.y)).rgb;
        c += texture(Picture, texCoord + vec2(-s.x, s.y)).rgb;
        c += texture(Picture, texCoord + vec2(s.x, s.y)).rgb;
        c /= 8.0;
        c = min(c, vec3(24.0));
    } else {
        c = texture(Picture, texCoord + vec2(-2.0 * s.x, 0.0)).rgb + texture(Picture, texCoord + vec2(2.0 * s.x, 0.0)).rgb
                + texture(Picture, texCoord + vec2(0.0, -2.0 * s.y)).rgb + texture(Picture, texCoord + vec2(0.0, 2.0 * s.y)).rgb;
        c += 2.0 * (texture(Picture, texCoord + vec2(-s.x, -s.y)).rgb + texture(Picture, texCoord + vec2(s.x, -s.y)).rgb
                + texture(Picture, texCoord + vec2(-s.x, s.y)).rgb + texture(Picture, texCoord + vec2(s.x, s.y)).rgb);
        c /= 12.0;
    }
    fragColor = vec4(c, 1.0);
}
