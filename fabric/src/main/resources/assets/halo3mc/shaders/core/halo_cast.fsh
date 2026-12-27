#version 330
#extension GL_ARB_separate_shader_objects : require

// The shadows of Halo's things on the world, and the light of muzzle flashes, plasma and explosions on everything
// Minecraft draws. Halo's own models have that light already; they say so in the picture's alpha.

#include <minecraft:projection.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_shadow.glsl>

uniform sampler2D Picture;
uniform sampler2D SceneDepth;
uniform sampler2D Gel;
uniform sampler2D Walls;
uniform sampler2D ShadowNear;
uniform sampler2D ShadowWide;

layout(location = 0) out vec4 fragColor;

ivec2 last;

vec3 place(ivec2 at) {
    float depth = texelFetch(SceneDepth, clamp(at, ivec2(0), last), 0).r;
    float ahead = min(ProjMat[3][2] / max(depth + ProjMat[2][2], 1e-6), 1e4);
    vec2 flat_ = (vec2(at) + 0.5) / vec2(last + 1) * 2.0 - 1.0;
    return vec3((flat_.x + ProjMat[2][0]) / ProjMat[0][0] * ahead, (flat_.y + ProjMat[2][1]) / ProjMat[1][1] * ahead, -ahead);
}

vec3 light(ivec2 at) {
    return pow(texelFetch(Picture, clamp(at, ivec2(0), last), 0).rgb, vec3(2.2));
}

// How much of the light something keeps from a place. slack: how far behind it that begins.
float shadow(sampler2D picture, vec4 box, vec3 at, float slack) {
    vec2 uv = (at.xy - box.xy) * box.z * 0.5 + 0.5;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        return 0.0;
    }
    vec4 c = textureLod(picture, uv, 3.0);
    if (c.r < 0.002) {
        return 0.0;
    }
    // The further it is from what throws it the softer it gets.
    float off = max(at.z - c.g / c.r, 0.0);
    c = textureLod(picture, uv, log2(max((0.018 + 0.013 * off) / box.w, 1.0)));
    if (c.r < 0.002) {
        return 0.0;
    }
    off = at.z - c.g / c.r;
    return c.a * smoothstep(slack, slack + 0.12, off) * (1.0 - smoothstep(0.75, 1.0, off * c.r / c.b));
}

float shaded(vec3 p, float slack) {
    vec3 at = vec3(dot(p, ShadowRight.xyz), dot(p, ShadowUp.xyz), dot(p, ShadowAway.xyz));
    vec2 out_ = abs(at.xy - ShadowBox[0].xy) * ShadowBox[0].z;
    float near = 1.0 - smoothstep(0.8, 0.97, max(out_.x, out_.y));
    float dark = near > 0.0 ? shadow(ShadowNear, ShadowBox[0], at, slack) * near : 0.0;
    return near < 1.0 ? dark + shadow(ShadowWide, ShadowBox[1], at, slack) * (1.0 - near) : dark;
}

const int SIDE = 24;

// How far a lamp's light gets one way, as far as any of four directions side by side: at a slant the ground is hit much
// sooner just below than just above, and is no shadow for that.
float freed(int lamp, ivec2 at) {
    float most = 0.0;
    for (int i = 0; i < 4; i++) {
        most = max(most, texelFetch(Walls, ivec2(lamp * SIDE, 0) + clamp(at + ivec2(i & 1, i >> 1), ivec2(0), ivec2(SIDE - 1)), 0).r);
    }
    return most;
}

// Whether the light of a lamp gets to a place or a wall stands between, 0 to 1. to: from the place to the lamp.
float reached(int lamp, vec3 to, float far) {
    vec3 d = -to / max(far, 1e-3);
    d /= abs(d.x) + abs(d.y) + abs(d.z);
    vec2 uv = d.y >= 0.0 ? d.xz : (1.0 - abs(d.zx)) * vec2(d.x < 0.0 ? -1.0 : 1.0, d.z < 0.0 ? -1.0 : 1.0);
    vec2 p = (uv * 0.5 + 0.5) * float(SIDE) - 0.5;
    ivec2 base = ivec2(floor(p));
    vec2 part = p - vec2(base);
    float needs = far - 0.6 - far * 0.06;
    float reach = LampPlace[lamp].w;
    vec4 open;
    for (int i = 0; i < 4; i++) {
        open[i] = smoothstep(-0.5, 0.25, freed(lamp, base + ivec2(i & 1, i >> 1) - 1 + ivec2(part.x > 0.5 ? 1 : 0, part.y > 0.5 ? 1 : 0)) * reach - needs);
    }
    return mix(mix(open.x, open.y, part.x), mix(open.z, open.w, part.x), part.y);
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    last = textureSize(SceneDepth, 0) - 1;
    vec4 seen = texelFetch(Picture, at, 0);
    if (texelFetch(SceneDepth, at, 0).r <= 0.0) {
        discard;
    }
    bool thing = seen.a > 0.2 && seen.a < 0.3;
    bool lit = thing || seen.a > 0.45 && seen.a < 0.55;
    vec3 here = place(at);
    mat3 turn = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz);
    vec3 p = turn * here;
    float dark = ShadowRight.w > 0.0 ? shaded(p, thing ? 0.9 : 0.0) : 0.0;
    bool any = false;
    for (int i = 0; i < min(LampCount.x, 16) && !lit; i++) {
        any = any || distance(LampPlace[i].xyz, p) < LampPlace[i].w;
    }
    if (!any && dark <= 0.0) {
        discard;
    }
    // The side of the edge that belongs to the same face is the nearer one.
    vec3 l = here - place(at - ivec2(1, 0)), r = place(at + ivec2(1, 0)) - here;
    vec3 d = here - place(at - ivec2(0, 1)), u = place(at + ivec2(0, 1)) - here;
    vec3 n = turn * normalize(cross(abs(l.z) < abs(r.z) ? l : r, abs(d.z) < abs(u.z) ? d : u));
    // What faces away from the light is dark already.
    dark *= clamp(0.35 - dot(n, ShadowAway.xyz) * 1.6, 0.0, 1.0);
    seen.rgb *= pow(1.0 - dark * vec3(1.0, 0.96, 0.87), vec3(1.0 / 2.2));
    if (!any) {
        fragColor = seen;
        return;
    }
    vec3 shone = vec3(0.0);
    for (int i = 0; i < min(LampCount.x, 16); i++) {
        vec3 to = LampPlace[i].xyz - p;
        float far = length(to);
        if (far < LampPlace[i].w) {
            vec3 fall = vec3(beamed(i, to, far));
            if (LampWay[i].w < 0.0) {
                float off = aside(i, to, far);
                fall = off >= 1.0 ? vec3(0.0) : gets(i, far) * pow(textureLod(Gel, vec2(0.5 + 0.5 * off, 0.5), 0.0).rgb, vec3(2.2));
            }
            shone += LampColour[i].rgb * fall * reached(i, to, far) * max(dot(n, to / max(far, 1e-3)) * 0.9 + 0.1, 0.0);
        }
    }
    // How light a thing is by itself: what is seen of it, against how bright everything around it is seen.
    vec3 c = pow(seen.rgb, vec3(2.2));
    float around = dot(c, vec3(0.2126, 0.7152, 0.0722));
    for (int i = 0; i < 8; i++) {
        vec2 off = vec2(cos(float(i) * 0.785398), sin(float(i) * 0.785398)) * (i % 2 == 0 ? 14.0 : 7.0);
        around += dot(light(at + ivec2(off)), vec3(0.2126, 0.7152, 0.0722));
    }
    vec3 own = min(c / vec3(SunColour.w, SkyColour.w, HorizonColour.w) / max(around / 9.0, 0.0008) * 0.26, vec3(1.0));
    c += (1.0 - c) * (1.0 - exp(-own * shone));
    fragColor = vec4(pow(c, vec3(1.0 / 2.2)), seen.a);
}
