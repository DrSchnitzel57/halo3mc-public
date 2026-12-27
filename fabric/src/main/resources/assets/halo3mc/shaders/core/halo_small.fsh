#version 330
#extension GL_ARB_separate_shader_objects : require

// The picture made small: sixteen spots of it for each.

uniform sampler2D Picture;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 one = 1.0 / vec2(64.0, 36.0);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 16; i++) {
        vec2 at = (floor(gl_FragCoord.xy) + (vec2(i & 3, i >> 2) + 0.5) * 0.25) * one;
        sum += textureLod(Picture, at, 0.0).rgb;
    }
    fragColor = vec4(sum / 16.0, 1.0);
}
