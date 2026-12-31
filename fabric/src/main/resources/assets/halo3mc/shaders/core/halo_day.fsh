#version 330
#extension GL_ARB_separate_shader_objects : require

// Halo's daylight on Minecraft's land: warm where the sun is, the blue of the sky where it is not.

#include <minecraft:projection.glsl>
#include <halo3mc:halo_frame.glsl>

layout(std140) uniform HaloDay {
    vec4 Eye;
    vec4 Force;
};

uniform sampler2D Picture;
uniform sampler2D SceneDepth;
uniform sampler2D Mask;

layout(location = 0) out vec4 fragColor;

ivec2 last;

float ahead(ivec2 at) {
    return min(ProjMat[3][2] / max(texelFetch(SceneDepth, clamp(at, ivec2(0), last), 0).r + ProjMat[2][2], 1e-6), 1e4);
}

vec3 place(ivec2 at) {
    float far = ahead(at);
    vec2 flat_ = (vec2(at) + 0.5) / vec2(last + 1) * 2.0 - 1.0;
    return vec3((flat_.x + ProjMat[2][0]) / ProjMat[0][0] * far, (flat_.y + ProjMat[2][1]) / ProjMat[1][1] * far, -far);
}

float grey(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    last = textureSize(SceneDepth, 0) - 1;
    vec4 seen = texelFetch(Picture, at, 0);
    // The sky is as it is, and Halo's own things have had their light already.
    if (texelFetch(SceneDepth, at, 0).r <= 0.0 || seen.a > 0.2 && seen.a < 0.3 || seen.a > 0.45 && seen.a < 0.55) {
        discard;
    }
    vec3 here = place(at);
    // The coarse picture of the light, from those of its places that belong to the same face.
    ivec2 edge = textureSize(Mask, 0) - 1, base = at / 2;
    vec2 sum = vec2(0.0);
    float all = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 m = clamp(base + ivec2(x, y), ivec2(0), edge);
            float same = exp(-abs(ahead(m * 2) + here.z) * 6.0 / (0.3 - here.z * 0.05)) + 1e-4;
            float w = same * (x == 0 && y == 0 ? 1.0 : x == 0 || y == 0 ? 0.8 : 0.6);
            sum += texelFetch(Mask, m, 0).rg * w;
            all += w;
        }
    }
    sum /= all;
    vec3 l = here - place(at - ivec2(1, 0)), r = place(at + ivec2(1, 0)) - here;
    vec3 d = here - place(at - ivec2(0, 1)), u = place(at + ivec2(0, 1)) - here;
    vec3 n = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz) * normalize(cross(abs(l.z) < abs(r.z) ? l : r, abs(d.z) < abs(u.z) ? d : u));
    float faces = max(dot(n, SunDirection.xyz), 0.0);
    vec3 sky = mix(vec3(1.0), SkyColour.rgb / max(grey(SkyColour.rgb), 1e-3), 0.45) * 0.62;
    vec3 sun = SunColour.rgb / max(grey(SunColour.rgb), 1e-3) * (0.95 * faces) * sum.r;
    // Minecraft has made the sides darker by itself, whichever way the sun stands.
    float sides = 1.0 + 0.18 * (1.0 - abs(n.y));
    float much = sum.g * Force.x;
    vec3 c = pow(seen.rgb, vec3(2.2)) * mix(vec3(1.0), (sky + sun) * sides, much);
    // Bright things run into white softly instead of being cut off.
    vec3 over = max(c - 0.7, vec3(0.0));
    c = min(c, vec3(0.7)) + over / (1.0 + over * 1.6);
    fragColor = vec4(pow(c, vec3(1.0 / 2.2)), seen.a);
}
