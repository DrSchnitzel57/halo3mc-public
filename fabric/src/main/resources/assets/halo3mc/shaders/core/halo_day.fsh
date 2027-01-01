#version 330
#extension GL_ARB_separate_shader_objects : require

// Halo's daylight on Minecraft's land: warm where the sun is, the blue of the sky where it is not.

#include <minecraft:projection.glsl>
#include <minecraft:fog.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_place.glsl>

layout(std140) uniform HaloDay {
    vec4 Eye;
    vec4 Force;     // x: how much of all this; w: how high the clouds are
    vec4 Far;       // x: how near the depth of the far land begins, y, z: from where to where its haze grows; w: whether there is any
};

uniform sampler2D Picture;
uniform sampler2D SceneDepth;
uniform sampler2D Mask;
uniform sampler2D FarDepth;

layout(location = 0) out vec4 fragColor;

ivec2 last;

mat4 back;

vec3 place(ivec2 at) {
    return placed(back, at, last, texelFetch(SceneDepth, clamp(at, ivec2(0), last), 0).r);
}

// Distant Horizons' land is not in Minecraft's depth, and its own counts from further out.
vec3 farPlace(ivec2 at) {
    return placed(back, at, last, texelFetch(FarDepth, clamp(at, ivec2(0), last), 0).r * 0.05 / Far.x);
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    last = textureSize(SceneDepth, 0) - 1;
    back = inverse(ProjMat);
    vec4 seen = texelFetch(Picture, at, 0);
    // The sky is as it is, and Halo's own things have had their light already.
    bool far = texelFetch(SceneDepth, at, 0).r <= 0.0;
    if (far && (Far.w < 0.5 || textureSize(FarDepth, 0) != last + 1 || texelFetch(FarDepth, at, 0).r <= 0.0) || !far && (seen.a > 0.2 && seen.a < 0.3 || seen.a > 0.45 && seen.a < 0.55)) {
        discard;
    }
    vec3 here = far ? farPlace(at) : place(at);
    // The coarse picture of the light, from those of its places that belong to the same face.
    ivec2 edge = textureSize(Mask, 0) - 1, base = at / 2;
    vec2 sum = vec2(0.0);
    float all = 0.0;
    for (int y = -1; y <= 1 && !far; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 m = clamp(base + ivec2(x, y), ivec2(0), edge);
            float same = exp(-abs(place(m * 2).z - here.z) * 6.0 / (0.3 - here.z * 0.05)) + 1e-4;
            float w = same * (x == 0 && y == 0 ? 1.0 : x == 0 || y == 0 ? 0.8 : 0.6);
            sum += texelFetch(Mask, m, 0).rg * w;
            all += w;
        }
    }
    // Nobody knows what stands between the sun and the far land: it has all of it.
    sum = far ? vec2(1.0) : sum / all;
    vec3 l = here - (far ? farPlace(at - ivec2(1, 0)) : place(at - ivec2(1, 0))), r = (far ? farPlace(at + ivec2(1, 0)) : place(at + ivec2(1, 0))) - here;
    vec3 d = here - (far ? farPlace(at - ivec2(0, 1)) : place(at - ivec2(0, 1))), u = (far ? farPlace(at + ivec2(0, 1)) : place(at + ivec2(0, 1))) - here;
    vec3 n = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz) * normalize(cross(abs(l.z) < abs(r.z) ? l : r, abs(d.z) < abs(u.z) ? d : u));
    float faces = max(dot(n, SunDirection.xyz), 0.0);
    vec3 rel = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz) * here;
    // Clouds have been given their light by Minecraft.
    float cloud = step(Force.w - 0.3, Eye.y + rel.y) * step(Eye.y + rel.y, Force.w + 4.3);
    // Late and early the sun is gold and the shadows are filled by all of the glowing sky; the moon is weak and blue.
    float low = 1.0 - clamp((SunDirection.y - 0.08) / 0.42, 0.0, 1.0);
    bool night = SunColour.b > SunColour.r;
    vec3 sun = night ? vec3(0.42, 0.52, 0.80) : mix(vec3(1.40, 1.13, 0.73), vec3(2.20, 1.20, 0.50), low);
    vec3 sky = night ? vec3(0.60, 0.67, 0.84) : mix(vec3(0.36, 0.42, 0.53), vec3(0.56, 0.50, 0.54), low);
    // Sunlit ground lights what stands on it from below.
    vec3 light = sky * (0.88 + 0.12 * n.y) + sun * (faces * sum.r + 0.13 * (0.5 - 0.5 * n.y) * max(SunDirection.y, 0.0));
    // Minecraft has made the sides darker by itself, whichever way the sun stands.
    light *= 1.0 + 0.24 * (1.0 - abs(n.y));
    // Only what is there gets it, not the mist in front of it.
    float mist = min(total_fog_value(fog_spherical_distance(rel), fog_cylindrical_distance(rel), FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd)
            * FogColor.a, 0.97);
    if (far) {
        float deep = 2.5 * clamp((length(rel) - Far.y) / (Far.z - Far.y), 0.0, 1.0);
        mist = min(1.0 - exp(-deep * deep), 0.97);
    }
    vec3 bare = max(seen.rgb - FogColor.rgb * mist, vec3(0.0)) / (1.0 - mist);
    vec3 c = pow(bare, vec3(2.2)) * mix(vec3(1.0), light, sum.g * Force.x * (1.0 - cloud));
    // Bright things run into white softly instead of being cut off.
    vec3 over = max(c - 0.6, vec3(0.0));
    c = min(c, vec3(0.6)) + over / (1.0 + over * 1.4);
    fragColor = vec4(mix(pow(c, vec3(1.0 / 2.2)), FogColor.rgb, mist), seen.a);
}
