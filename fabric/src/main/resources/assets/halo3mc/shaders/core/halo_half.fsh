#version 330
#extension GL_ARB_separate_shader_objects : require

// A picture half as wide, each dot of it from sixteen, so that it gets soft without getting blocky.

uniform sampler2D Picture;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 one = 1.0 / vec2(textureSize(Picture, 0)), at = gl_FragCoord.xy * 2.0 * one;
    fragColor = vec4((textureLod(Picture, at + one * vec2(-1.0, -1.0), 0.0).rgb + textureLod(Picture, at + one * vec2(1.0, -1.0), 0.0).rgb
            + textureLod(Picture, at + one * vec2(-1.0, 1.0), 0.0).rgb + textureLod(Picture, at + one * vec2(1.0, 1.0), 0.0).rgb) * 0.25, 1.0);
}
