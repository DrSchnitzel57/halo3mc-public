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
    vec4 Above;     // the sky overhead as it is shown; w: seconds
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

float speck(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float hills(vec2 p) {
    vec2 c = floor(p), f = p - c;
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(speck(c), speck(c + vec2(1.0, 0.0)), f.x), mix(speck(c + vec2(0.0, 1.0)), speck(c + vec2(1.0, 1.0)), f.x), f.y);
}

// Three sizes of ripples; the small ones end where they would be smaller than a dot of the picture.
float swell(vec2 p, vec3 each) {
    float t = Above.w;
    return each.x * hills(p * 0.9 + vec2(t * 0.42, t * 0.25)) + each.y * hills(p * 2.3 + vec2(-t * 0.55, t * 0.40)) + (each.z > 0.0 ? each.z * hills(p * 5.1 + vec2(t * 0.7, -t * 0.9)) : 0.0);
}

// Which way still water looks up at a place, the calmer the farther it is, since nobody could tell one ripple from the next there.
vec3 ripples(vec2 p, float off) {
    vec3 each = vec3(1.0, 0.55, 0.25) * clamp(1.15 - off / vec3(170.0, 75.0, 28.0), vec3(0.12, 0.0, 0.0), vec3(1.0));
    float h = swell(p, each), steep = 0.13 / (1.0 + off * 0.035);
    return normalize(vec3((h - swell(p + vec2(0.12, 0.0), each)) / 0.12 * steep, 1.0, (h - swell(p + vec2(0.0, 0.12), each)) / 0.12 * steep));
}

// What is seen in still water: whatever of the picture lies that way, and where that ends, the sky. Amounts of light; `light` is what the land has to get yet.
vec3 mirrored(vec3 from, vec3 way, vec3 world, vec3 light, float open) {
    vec3 sky = mix(FogColor.rgb, Above.rgb, smoothstep(0.0, 0.45, world.y)) * open;
    float t = 0.0, by = 0.3 + length(from) * 0.012;
    vec2 size = vec2(last + 1);
    for (int i = 0; i < 26; i++) {
        t += by;
        vec3 q = from + way * t;
        vec4 c = ProjMat * vec4(q, 1.0);
        vec2 s = c.xy / c.w * 0.5 + 0.5;
        if (q.z > -0.05 || c.w <= 0.0 || any(lessThan(s, vec2(0.0))) || any(greaterThanEqual(s, vec2(1.0)))) {
            break;
        }
        ivec2 a = ivec2(s * size);
        if (texelFetch(SceneDepth, a, 0).r > 0.0) {
            float before = place(a).z - q.z;
            if (before > 0.0 && before < by * 1.6 + 0.5) {
                float low = t - by, high = t;
                for (int k = 0; k < 5; k++) {
                    float half_ = (low + high) * 0.5;
                    vec4 m = ProjMat * vec4(from + way * half_, 1.0);
                    ivec2 b = clamp(ivec2((m.xy / m.w * 0.5 + 0.5) * size), ivec2(0), last);
                    if (texelFetch(SceneDepth, b, 0).r > 0.0 && place(b).z > (from + way * half_).z) {
                        high = half_;
                        a = b;
                    } else {
                        low = half_;
                    }
                }
                vec4 hit = texelFetch(Picture, a, 0);
                bool lit = hit.a > 0.2 && hit.a < 0.3 || hit.a > 0.45 && hit.a < 0.55;
                vec2 rim = min(s, 1.0 - s);
                return mix(pow(sky, vec3(2.2)), pow(hit.rgb, vec3(2.2)) * (lit ? vec3(1.0) : light), smoothstep(0.0, 0.06, min(rim.x, rim.y)));
            }
        }
        by *= 1.24;
    }
    vec4 c = ProjMat * vec4(way * 2000.0, 1.0);
    if (c.w > 0.0) {
        vec2 s = c.xy / c.w * 0.5 + 0.5, rim = min(s, 1.0 - s);
        if (rim.x > 0.0 && rim.y > 0.0) {
            sky = mix(sky, texelFetch(Picture, ivec2(s * size), 0).rgb, smoothstep(0.0, 0.10, min(rim.x, rim.y)));
        }
    }
    return pow(sky, vec3(2.2));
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
    // Still water stands a little below the edge of its block, which nothing else does that is blue or green and quite even. It shows what is above it, the more the
    // flatter one looks at it, and the sun lies on it.
    float off = length(rel);
    if (!far && n.y > 0.985 - off * 0.001 && abs(fract(Eye.y + rel.y) - 0.8889) < min(0.006 + off * 0.0004, 0.035) && max(bare.g, bare.b) > bare.r * 1.03) {
        mat3 turn = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz);
        vec3 eye = rel / max(off, 1e-4), up = ripples(Eye.xz + rel.xz, off), way = reflect(eye, up);
        way.y = max(way.y, 0.015);
        way = normalize(way);
        float flat_ = 1.0 - clamp(dot(-eye, up), 0.0, 1.0), much = 0.03 + 0.85 * flat_ * flat_ * flat_ * flat_ * flat_;
        // Straight down one sees the bottom, and hardly anything else.
        c = mix(c, much < 0.036 ? pow(Above.rgb * sum.g, vec3(2.2)) : mirrored(here, transpose(turn) * way, way, mix(vec3(1.0), sky * 0.9 + sun * 0.4, Force.x), sum.g), much);
        float shine = pow(max(dot(normalize(SunDirection.xyz - eye), up), 0.0), 260.0) * (night ? 0.5 : 5.0) * sum.r * min(Force.x * 2.0, 1.0);
        c += sun * shine;
    }
    // Bright things run into white softly instead of being cut off.
    vec3 over = max(c - 0.6, vec3(0.0));
    c = min(c, vec3(0.6)) + over / (1.0 + over * 1.4);
    fragColor = vec4(mix(pow(c, vec3(1.0 / 2.2)), FogColor.rgb, mist), seen.a);
}
