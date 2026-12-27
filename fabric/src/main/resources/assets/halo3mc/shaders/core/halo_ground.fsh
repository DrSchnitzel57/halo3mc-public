#version 330
#extension GL_ARB_separate_shader_objects : require
#ifdef HALO_EARLY
#extension GL_ARB_shader_image_load_store : require
// How far off it is has been drawn already: what does not match is left out before anything is worked out for it.
layout(early_fragment_tests) in;
#endif

#define HALO_FRAGMENT
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_shown.glsl>
#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_groove.glsl>

// Halo's ground: up to four kinds of soil, rock and snow laid over each other by a painted picture, each with its own
// colour, detail, bumps and shine, lit by the light Bungie baked for the level.

layout(std140) uniform HaloGround {
    ivec4 Kind;          // kinds in use, kinds that shine (bits), pictures stored for the eye (bits), 1 with all four in use
    vec4 BlendPlace;
    vec4 Place[16];      // four a kind: colour, detail, bumps, fine bumps
    vec4 Shine[4];       // diffuse, specular, power, how steeply it grows at the edge
    vec4 Share[4];       // all around, brightest light, surroundings, how much of the shine takes the colour
    vec4 Tint[4];        // colour of the shine; w: brightness of the whole
};

uniform sampler2D BlendMap;
uniform sampler2D Base0;
uniform sampler2D Detail0;
uniform sampler2D Bump0;
uniform sampler2D Fine0;     // with four kinds in use there are no fine bumps, and the fourth has these three
uniform sampler2D Base1;
uniform sampler2D Detail1;
uniform sampler2D Bump1;
uniform sampler2D Fine1;
uniform sampler2D Base2;
uniform sampler2D Detail2;
uniform sampler2D Bump2;
uniform sampler2D Fine2;

layout(location = 0) in vec3 vPosition;
layout(location = 1) in vec2 vUv;
layout(location = 2) in vec3 vNormal;
layout(location = 3) in vec4 vTangent;
layout(location = 11) in vec2 vFog;

layout(location = 0) out vec4 fragColor;

const float DETAIL = 4.59479;
const float PI = 3.14159265;

vec3 light(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(2.2));
}

vec4 seen(vec4 c, int bit) {
    return (Kind.z & (1 << bit)) != 0 ? vec4(light(c.rgb), c.a) : c;
}

vec2 place(int i) {
    return vUv * Place[i].xy + Place[i].zw;
}

bool used(int kind) {
    return (Kind.x & (1 << kind)) != 0;
}

void main() {
    if (gone(vPosition - Origin.xyz, normalize(vNormal))) {
        discard;
    }
    readProbe();
    vec3 geometric = normalize(gl_FrontFacing ? vNormal : -vNormal);
    vec3 tangent = normalize(vTangent.xyz - geometric * dot(vTangent.xyz, geometric));
    vec3 binormal = cross(geometric, tangent) * vTangent.w * (gl_FrontFacing ? 1.0 : -1.0);
    vec3 toEye = normalize(-vPosition);

    vec4 share = texture(BlendMap, vUv * BlendPlace.xy + BlendPlace.zw);
    share *= vec4(used(0), used(1), used(2), used(3));
    share /= max(share.x + share.y + share.z + share.w, 1e-4);

    vec4 albedo = vec4(0.0);
    vec2 bump = vec2(0.0);
    bool four = Kind.w != 0;
    if (share.x > 0.002) {
        vec4 b = seen(texture(Base0, place(0)), 1);
        vec4 d = seen(texture(Detail0, place(1)), 2);
        albedo += vec4(b.rgb * d.rgb * DETAIL, b.a * d.a) * share.x;
        bump += (texture(Bump0, place(2)).rg + (four ? vec2(0.0) : texture(Fine0, place(3)).rg)) * share.x;
    }
    if (share.y > 0.002) {
        vec4 b = seen(texture(Base1, place(4)), 5);
        vec4 d = seen(texture(Detail1, place(5)), 6);
        albedo += vec4(b.rgb * d.rgb * DETAIL, b.a * d.a) * share.y;
        bump += (texture(Bump1, place(6)).rg + (four ? vec2(0.0) : texture(Fine1, place(7)).rg)) * share.y;
    }
    if (share.z > 0.002) {
        vec4 b = seen(texture(Base2, place(8)), 9);
        vec4 d = seen(texture(Detail2, place(9)), 10);
        albedo += vec4(b.rgb * d.rgb * DETAIL, b.a * d.a) * share.z;
        bump += (texture(Bump2, place(10)).rg + (four ? vec2(0.0) : texture(Fine2, place(11)).rg)) * share.z;
    }
    if (four && share.w > 0.002) {
        vec4 b = seen(texture(Fine0, place(12)), 4);
        vec4 d = seen(texture(Fine1, place(13)), 8);
        albedo += vec4(b.rgb * d.rgb * DETAIL, b.a * d.a) * share.w;
        bump += texture(Fine2, place(14)).rg * share.w;
    }
    vec3 n = normalize(tangent * bump.x + binormal * bump.y + geometric * sqrt(max(1.0 - dot(bump, bump), 0.0)));
    if (vKind == 1) {
        albedo.rgb *= groove(vPosition - Origin.xyz, geometric, n);
    }

    // What shines, by how much of each kind is here.
    float dull = dot(share, vec4(Shine[0].x, Shine[1].x, Shine[2].x, Shine[3].x));
    vec4 tint = vec4(0.0);
    float power = 0.001;
    float steep = 0.005;
    float weight = 0.001;
    vec3 amount = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        if ((Kind.y & (1 << i)) != 0) {
            float w = share[i];
            tint += vec4(Tint[i].rgb * (1.0 - Share[i].w), Share[i].w) * w;
            amount += Share[i].xyz * w * Shine[i].y;
            power += Shine[i].z * w;
            steep += Shine[i].w * w;
            weight += w;
        }
    }
    power /= weight;
    steep /= weight;

    float level = Origin.w;
    float facing = max(dot(n, brightest), 0.0) * smoothstep(-0.12, 0.2, dot(geometric, brightest));
    facing = max(facing, stepped(dot(geometric, brightest)));
    vec3 diffuse = (probeOn(n) + brightestLight * 0.281 * facing) * level;
    vec3 r = reflect(-toEye, n);
    float nv = clamp(dot(n, toEye), 0.0, 1.0);
    for (int i = 0; i < min(LampCount.x, 16); i++) {
        vec3 to = LampPlace[i].xyz - vPosition;
        float far = length(to);
        if (far < LampPlace[i].w) {
            diffuse += LampColour[i].rgb * beamed(i, to, far) * max(dot(n, to / max(far, 1e-3)), 0.0);
        }
    }
    vec3 colour = albedo.rgb * diffuse * dull;
    if (Kind.y != 0) {
        vec3 edge = mix(mix(tint.rgb, albedo.rgb, clamp(tint.a, 0.0, 1.0)), vec3(1.0), pow(1.0 - nv, max(steep, 0.01)));
        vec3 glint = brightestLight * level * pow(max(dot(brightest, r), 0.0), max(power, 0.1)) * (power + 1.0) / (2.0 * PI) * step(0.0, dot(n, brightest));
        vec3 round = probeOn(r) * level;
        colour += albedo.a * edge * (glint * amount.y + round * amount.x + round * amount.z * 0.5);
    }

    vec3 left;
    vec3 added;
    haze(vPosition, left, added);
    colour = shown(colour * left + added * level);
    float fog = total_fog_value(vFog.x, vFog.y, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a;
    fragColor = vec4(mix(colour, FogColor.rgb, fog), LIT);
}
