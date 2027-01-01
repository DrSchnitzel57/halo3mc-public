#version 330
#extension GL_ARB_separate_shader_objects : require

// The far land over the sky, its edge against it softened.

layout(std140) uniform HaloVista {
    vec4 Eye;
    vec4 Haze;
    vec4 Mist;
    vec4 Sun;
    vec4 Hour;
    vec4 Chunks;
};

uniform sampler2D Picture;

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy), last = textureSize(Picture, 0) - 1;
    vec4 sum = vec4(0.0);
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec4 c = texelFetch(Picture, clamp(at + ivec2(x, y), ivec2(0), last), 0);
            float w = x == 0 && y == 0 ? 4.0 : x == 0 || y == 0 ? 2.0 : 1.0;
            sum += vec4(c.rgb * c.a, c.a) * w;
        }
    }
    vec4 here = texelFetch(Picture, at, 0);
    float a = sum.a / 16.0;
    if (a <= 0.0) {
        discard;
    }
    fragColor = vec4(a >= 0.999 ? here.rgb : sum.rgb / sum.a, a * Haze.a);
}
