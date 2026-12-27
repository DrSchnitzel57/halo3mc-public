#version 330
#extension GL_ARB_separate_shader_objects : require

// Lays smoke and fire that were drawn in a coarser picture over the full one, keeping sharp what stands in them.

#include <minecraft:projection.glsl>

uniform sampler2D Thin;
uniform sampler2D ThinGlow;
uniform sampler2D ThinDepth;
uniform sampler2D SceneDepth;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 fragGlow;

float ahead(float depth) {
    return min(ProjMat[3][2] / max(depth + ProjMat[2][2], 1e-6), 1e5);
}

void main() {
    vec2 p = gl_FragCoord.xy * 0.5 - 0.5;
    ivec2 base = ivec2(floor(p));
    vec2 f = p - vec2(base);
    ivec2 last = textureSize(Thin, 0) - 1;
    float here = ahead(texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r);
    vec4 c = vec4(0.0);
    vec4 g = vec4(0.0);
    float all = 0.0;
    for (int i = 0; i < 4; i++) {
        ivec2 o = ivec2(i & 1, i >> 1);
        ivec2 at = clamp(base + o, ivec2(0), last);
        float there = ahead(texelFetch(ThinDepth, at, 0).r);
        vec2 near = mix(1.0 - f, f, vec2(o));
        float w = near.x * near.y * (0.002 + clamp(1.0 - abs(there - here) / max(min(here, there), 0.05) * 12.0, 0.0, 1.0));
        c += texelFetch(Thin, at, 0) * w;
        g += texelFetch(ThinGlow, at, 0) * w;
        all += w;
    }
    c /= all;
    g /= all;
    if (c.a > 0.9995 && max(c.r, max(c.g, c.b)) < 0.0005) {
        discard;
    }
    fragColor = c;
    fragGlow = vec4(g.rgb, c.a);
}
