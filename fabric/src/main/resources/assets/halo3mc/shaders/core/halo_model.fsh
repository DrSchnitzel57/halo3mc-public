#version 330
#extension GL_ARB_separate_shader_objects : require
#ifdef HALO_EARLY
#extension GL_ARB_shader_image_load_store : require
// How far off it is has been drawn already: what does not match is left out before anything is worked out for it.
layout(early_fragment_tests) in;
#endif

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <halo3mc:halo_material.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_shown.glsl>
#ifdef HALO_PROBE
#define HALO_FRAGMENT
#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_mirror.glsl>
#endif
#ifdef HALO_MAP
#include <halo3mc:halo_groove.glsl>
#endif
#ifdef HALO_BLOCK
#include <halo3mc:halo_blocks.glsl>
#include <halo3mc:halo_groove.glsl>
layout(location = 12) flat in float vEdged;
#endif

// Halo 3's own surface shading, following the shader sources in the editing kit: linear light, the
// artists' detail and paint layers, their specular models and glow, lit by Minecraft's sky and lamps.

uniform sampler2D BaseMap;
uniform sampler2D DetailMap;
uniform sampler2D DetailMap2;
uniform sampler2D MaskMap;
uniform sampler2D BumpMap;
uniform sampler2D BumpDetailMap;
uniform sampler2D IllumMap;
uniform sampler2D IllumMapA;
uniform sampler2D IllumMapB;
uniform sampler2D OcclusionMap;

layout(location = 0) in vec3 vPosition;
layout(location = 1) in vec2 vUv;
layout(location = 2) in vec3 vNormal;
layout(location = 3) in vec4 vTangent;
layout(location = 4) in vec4 vTransfer;
layout(location = 5) in vec3 vSkyLight;
layout(location = 6) in vec3 vBlockLight;
layout(location = 7) flat in vec4 vPaint0;
layout(location = 8) flat in vec4 vPaint1;
layout(location = 9) flat in vec4 vPaint2;
layout(location = 10) flat in vec4 vPaint3;
layout(location = 11) in vec2 vFog;

layout(location = 0) out vec4 fragColor;

const float DETAIL = 4.59479;
const float PI = 3.14159265;

vec3 light(vec3 shown) {
    return pow(max(shown, vec3(0.0)), vec3(2.2));
}

vec2 place(vec2 uv, int slot) {
    return uv * Xform[slot].xy + Xform[slot].zw;
}

vec4 linear(vec4 c, int slot) {
    if ((Draw.w & (1 << slot)) != 0) {
        c.rgb = light(c.rgb);
    }
    return c;
}

// ---------------------------------------------------------------- what the surface sees

// Light arriving over the half sphere around n. "open" is Bungie's baked self-shadowing.
#ifdef HALO_PROBE
// How much more a mirror gives back than chalk, for the same light: Halo's lights are written for the mirror.
const float GLINT = 3.5587;

vec3 surroundings(vec3 n) {
    return probeOn(n) * Origin.w;
}

vec3 mirrored(vec3 r, float rough) {
    vec3 turns = fwidth(r);
    float lod = max(6.0 * sqrt(max(turns.x, max(turns.y, turns.z))) - 0.6, clamp(rough, 0.0, 1.0) * 4.0);
    vec3 picture = around(vPosition - Origin.xyz, r, clamp(lod, 0.0, Sheet.w));
    if (picture.r >= 0.0) {
        return picture * probeAlong(r) * Origin.w;
    }
    vec3 c = probeAlong(r) * Origin.w * mix(2.2, 1.0, clamp(rough, 0.0, 1.0));
    float sun = max(dot(r, brightest), 0.0);
    return c + brightestLight * Origin.w * 0.281 * pow(sun, mix(180.0, 6.0, clamp(rough * 1.6, 0.0, 1.0))) * mix(1.6, 0.25, clamp(rough * 1.6, 0.0, 1.0));
}

#else
const float GLINT = 1.0;

vec3 surroundings(vec3 n) {
    float up = n.y;
    return up >= 0.0 ? mix(HorizonColour.rgb, SkyColour.rgb, up) : mix(HorizonColour.rgb, GroundColour.rgb, -up);
}

#ifdef HALO_ROUND
uniform sampler2D Round; // Round.java

// Where a way is on that picture.
vec2 folded(vec3 r) {
    r /= abs(r.x) + abs(r.y) + abs(r.z);
    vec2 at = r.y >= 0.0 ? r.xz : (1.0 - abs(r.zx)) * vec2(r.x >= 0.0 ? 1.0 : -1.0, r.z >= 0.0 ? 1.0 : -1.0);
    return at / 1.0625 * 0.5 + 0.5;
}
#endif

// What a mirror pointing along r shows; rougher surfaces see it more blurred.
vec3 mirrored(vec3 r, float rough) {
#ifdef HALO_ROUND
    if (LampCount.z == 1) {
        float even = clamp(rough * 1.6, 0.0, 1.0);
        vec3 around = pow(textureLod(Round, folded(r), even * 5.0).rgb, vec3(2.2));
        // As bright as the hour is for the eye: what matters is how it compares with the rest of what is around.
        vec3 all = pow(textureLod(Round, vec2(0.5), 5.0).rgb, vec3(2.2)) + pow(textureLod(Round, vec2(0.02), 5.0).rgb, vec3(2.2))
                + pow(textureLod(Round, vec2(0.95, 0.5), 5.0).rgb, vec3(2.2)) + pow(textureLod(Round, vec2(0.05, 0.5), 5.0).rgb, vec3(2.2))
                + pow(textureLod(Round, vec2(0.5, 0.95), 5.0).rgb, vec3(2.2)) + pow(textureLod(Round, vec2(0.5, 0.05), 5.0).rgb, vec3(2.2));
        float mean = max(dot(all, vec3(0.2126, 0.7152, 0.0722)) / 6.0, 0.004);
        around *= 0.62 / mean;
        // A bright sky over dark grass must not burn out: a visor stays golden.
        around /= 1.0 + 0.5 * max(around.r, max(around.g, around.b));
        return around * 1.3 + SunColour.rgb * SunDirection.w * pow(max(dot(r, SunDirection.xyz), 0.0), mix(220.0, 6.0, even)) * mix(2.4, 0.25, even);
    }
#endif
    float soft = mix(0.06, 1.0, clamp(rough, 0.0, 1.0));
    float edge = clamp(r.y / soft * 0.5 + 0.5, 0.0, 1.0);
    edge = edge * edge * (3.0 - 2.0 * edge);
    vec3 above = mix(HorizonColour.rgb * 1.35, SkyColour.rgb, smoothstep(0.0, 0.85, r.y));
    vec3 below = mix(HorizonColour.rgb * 0.55, GroundColour.rgb, smoothstep(0.0, 0.6, -r.y));
    vec3 c = mix(below, above, edge);
    float sun = max(dot(r, SunDirection.xyz), 0.0);
    return c + SunColour.rgb * SunDirection.w * pow(sun, mix(180.0, 6.0, clamp(rough * 1.6, 0.0, 1.0))) * mix(1.6, 0.25, clamp(rough * 1.6, 0.0, 1.0));
}
#endif

// ---------------------------------------------------------------- Halo's specular models

vec3 dielectric(vec3 f0, float vh) {
    vec3 root = sqrt(min(f0, vec3(0.999)));
    vec3 n = (1.0 + root) / (1.0 - root);
    vec3 g = sqrt(max(n * n + vh * vh - 1.0, vec3(0.0)));
    vec3 a = g + vh;
    vec3 b = g - vh;
    vec3 r = (vh * a - 1.0) / (vh * b + 1.0);
    return 0.5 * (b * b) / (a * a + 1e-5) * (1.0 + r * r);
}

vec3 cookTorrance(vec3 n, vec3 v, vec3 l, vec3 f0, float rough, float vertexNl) {
    float nl = dot(n, l);
    float nv = dot(n, v);
    float least = min(nl, nv);
    if (least <= 0.0) {
        return vec3(0.0);
    }
    vec3 h = normalize(v + l);
    float nh = dot(n, h);
    float vh = clamp(dot(v, h), 0.0, 1.0);
    float geometry = clamp(2.0 * nh * least / (vh + 1e-5), 0.0, 1.0);
    float m = max(rough, 0.05);
    m *= m;
    float c2 = nh * nh;
    float spread = exp((c2 - 1.0) / (m * c2)) / (m * c2 * c2 + 1e-5);
    vec3 s = spread * geometry / (PI * nv + 1e-5) * dielectric(f0, vh);
    return min(s, vec3(vertexNl + 1.0));
}

float phong(vec3 l, vec3 r, float power) {
    return pow(max(dot(l, r), 0.0), power) * (power + 1.0) / (2.0 * PI);
}

float noise(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

void main() {
    int kindAlbedo = Draw.z & 255;
    int kindModel = Draw.z >> 8 & 255;
    int kindGlow = Draw.z >> 16 & 255;
    bool hologram = (Draw.z >> 24) != 0;

#ifdef HALO_MAP
    if (gone(vPosition - Origin.xyz, normalize(vNormal))) {
        discard;
    }
#endif
#ifdef HALO_PROBE
    readProbe();
#endif
    if (vPaint1.w > 0.0 && -vPosition.z < vPaint1.w) {
        discard;    // first person: nothing closer to the eye than the guard
    }
    if (vPaint0.w < 0.999 && noise(gl_FragCoord.xy) >= vPaint0.w) {
        discard;
    }

    vec3 geometric = normalize(vNormal);
    if (!gl_FrontFacing) {
        geometric = -geometric;
    }
    vec3 tangent = normalize(vTangent.xyz - geometric * dot(vTangent.xyz, geometric));
    vec3 binormal = cross(geometric, tangent) * vTangent.w * (gl_FrontFacing ? 1.0 : -1.0);
    vec3 toEye = normalize(-vPosition);

    vec2 uv = vUv;
    if (on(FLAG_PARALLAX)) {
        vec2 slope = vec2(dot(tangent, toEye), dot(binormal, toEye)) * FinalTint.w;
        if (kindModel == 3) {
            uv += (texture(DetailMap2, place(uv, SLOT_DETAIL2)).g - 0.5) * slope / Xform[SLOT_DETAIL2].xy;
        } else {
            uv += (texture(OcclusionMap, place(uv, SLOT_OCCLUSION)).g - 0.5) * slope / Xform[SLOT_OCCLUSION].xy;
        }
    }
    if (on(FLAG_ALPHA_TEST) && texture(DetailMap2, place(uv, SLOT_ALPHA)).a < 0.5) {
        discard;
    }

    // Bumps
    vec3 n = geometric;
    if (on(FLAG_BUMP)) {
        vec2 xy = texture(BumpMap, place(uv, SLOT_BUMP)).rg;
        vec3 bump = vec3(xy, sqrt(max(1.0 - dot(xy, xy), 0.0)));
        if (on(FLAG_BUMP_DETAIL)) {
            bump.xy += texture(BumpDetailMap, place(uv, SLOT_BUMP_DETAIL)).rg * Curves.z;
        }
        bump = normalize(bump);
        n = normalize(tangent * bump.x + binormal * bump.y + geometric * bump.z);
    }
    vec3 share = vec3(0.0);
    if (kindAlbedo == 11) {
        // Three kinds of stone laid over each other by a painted picture, as in halo_ground.
        share = texture(MaskMap, place(uv, SLOT_MASK)).rgb;
        share /= max(share.r + share.g + share.b, 1e-4);
        vec2 xy = texture(BumpMap, place(uv, SLOT_BUMP)).rg * share.r + texture(BumpDetailMap, place(uv, SLOT_BUMP_DETAIL)).rg * share.g
                + texture(OcclusionMap, place(uv, SLOT_OCCLUSION)).rg * share.b;
        n = normalize(tangent * xy.x + binormal * xy.y + geometric * sqrt(max(1.0 - dot(xy, xy), 0.0)));
    }

    // Paint and picture
    vec4 albedo;
    if (kindAlbedo == 2) {
        albedo = AlbedoColour;
    } else if (kindAlbedo == 10) {
        vec4 mask = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
        albedo = vec4(mix(vec3(1.0), vPaint0.rgb, mask.r) * mix(vec3(1.0), vPaint1.rgb, mask.g) * mix(vec3(1.0), vPaint2.rgb, mask.b), mask.a * vPaint2.a);
    } else if (kindAlbedo == 11) {
        vec4 first = linear(texture(BaseMap, place(uv, SLOT_BASE)), SLOT_BASE) * linear(texture(DetailMap, place(uv, SLOT_DETAIL)), SLOT_DETAIL);
        vec3 second = linear(texture(DetailMap2, place(uv, SLOT_DETAIL2)), SLOT_DETAIL2).rgb * linear(texture(IllumMap, place(uv, SLOT_ILLUM)), SLOT_ILLUM).rgb;
        vec3 third = linear(texture(IllumMapA, place(uv, SLOT_ILLUM_A)), SLOT_ILLUM_A).rgb * linear(texture(IllumMapB, place(uv, SLOT_ILLUM_B)), SLOT_ILLUM_B).rgb;
        // Only the first kind shines.
        albedo = vec4((first.rgb * share.r + second * share.g + third * share.b) * DETAIL, first.a * share.r);
    } else if (kindAlbedo >= 12) {
        // Writing that runs many layers deep under a skin with the lines of a screen across it.
        vec4 base = linear(texture(BaseMap, place(uv, SLOT_BASE)), SLOT_BASE);
        if (kindAlbedo == 13) {
            base.rgb = vec3(0.254, 0.291, 0.497); // a suit has the lines of the skin under it, and is as even as cloth
        }
        base *= AlbedoColour;
        vec4 lines = mix(vec4(1.0), linear(texture(MaskMap, place(gl_FragCoord.xy / ChannelA.w, SLOT_MASK)), SLOT_MASK), mix(ChannelA.z, ChannelA.y, base.a));
        vec2 at = place(uv, SLOT_DETAIL);
        vec2 deeper = vec2(dot(tangent, toEye), dot(binormal, toEye)) * Xform[SLOT_DETAIL].xy * vec2(ChannelA.x, 1.0) * Thin.x / Thin.z;
        vec4 inside = vec4(0.0);
        float left = 1.0;
        for (int i = 0; i < int(Thin.z); i++) {
            inside += left * linear(texture(DetailMap, at), SLOT_DETAIL);
            at -= deeper;
            left *= Thin.w;
        }
        inside /= Thin.z;
        inside = vec4(pow(inside.rgb, vec3(Thin.y)) * AlbedoColour2.rgb, inside.a * AlbedoColour2.a);
        albedo = vec4(base.rgb * lines.rgb + (1.0 - base.a) * inside.rgb, clamp(base.a * lines.a + (1.0 - base.a) * inside.a, 0.0, 1.0));
    } else {
        vec4 base = linear(texture(BaseMap, place(uv, SLOT_BASE)), SLOT_BASE);
        vec4 detail = linear(texture(DetailMap, place(uv, SLOT_DETAIL)), SLOT_DETAIL);
        if (kindAlbedo == 1 || kindAlbedo == 5) {
            vec4 second = linear(texture(DetailMap2, place(uv, SLOT_DETAIL2)), SLOT_DETAIL2);
            if (kindAlbedo == 1) {
                detail = mix(detail, second, base.a);
            } else {
                vec4 third = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
                detail = mix(detail, second, clamp(base.a * 2.0, 0.0, 1.0));
                detail = mix(detail, third, clamp(base.a * 2.0 - 1.0, 0.0, 1.0));
            }
            albedo = vec4(base.rgb * detail.rgb * DETAIL, detail.a);
        } else {
            albedo = vec4(base.rgb * detail.rgb * DETAIL, base.a * detail.a);
            if (kindAlbedo == 7 || kindAlbedo == 9) {
                vec4 second = linear(texture(DetailMap2, place(uv, SLOT_DETAIL2)), SLOT_DETAIL2);
                albedo *= vec4(second.rgb * DETAIL, second.a);
                if (kindAlbedo == 9) {
                    // Clouds: the painted picture says from where on they are to be seen at all.
                    float half_ = (base.a + 1.0) * 0.5;
                    float all_ = detail.a * second.a;
                    albedo.a = half_ * clamp((all_ - base.a) / max(half_ - base.a, 1e-4), 0.0, 1.0) + clamp(all_ - half_, 0.0, 1.0);
                }
            } else if (kindAlbedo == 6) {
                vec4 second = linear(texture(DetailMap2, place(uv, SLOT_DETAIL2)), SLOT_DETAIL2);
                vec4 over = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
                vec4 both = vec4(base.rgb * mix(detail.rgb, second.rgb, base.a) * DETAIL, 1.0);
                albedo = vec4(both.rgb * over.rgb * DETAIL, over.a * mix(detail.a, second.a, base.a));
            } else if (kindAlbedo == 3 || kindAlbedo == 4) {
                vec4 mask = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
                vec3 paint = mix(vec3(1.0), vPaint0.rgb, mask.r) * mix(vec3(1.0), vPaint1.rgb, mask.g);
                if (kindAlbedo == 4) {
                    paint *= mix(vec3(1.0), vPaint2.rgb, mask.b) * mix(vec3(1.0), vPaint3.rgb, mask.a);
                }
                albedo.rgb *= paint;
            } else if (kindAlbedo == 8) {
                vec4 mask = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
                albedo.rgb *= mix(vec3(1.0), AlbedoColour.rgb, mask.r) * mix(vec3(1.0), AlbedoColour2.rgb, mask.g)
                        * mix(vec3(1.0), AlbedoColour3.rgb, mask.b);
                albedo.a *= mix(1.0, AlbedoColour.a, mask.r) * mix(1.0, AlbedoColour2.a, mask.g)
                        * mix(1.0, AlbedoColour3.a, mask.b);
            }
        }
        if (kindAlbedo == 0) {
            albedo *= AlbedoColour;
        }
    }

    if (on(FLAG_PREMULTIPLIED) && kindAlbedo < 12) {
        albedo.rgb *= albedo.a; // what glows by itself is there whether or not the rest can be seen
    }

#ifdef HALO_MAP
    if (vKind == 1) {
        albedo.rgb *= groove(vPosition - Origin.xyz, geometric, n);
    }
#endif
#ifdef HALO_BLOCK
    if (vEdged > 0.5) {
        albedo.rgb *= groove(vPosition - Origin.xyz, geometric, n);
    }
#endif
    vec3 worldN = n;
    vec3 worldG = geometric;
    vec3 worldV = toEye;
    vec3 open = vTransfer.xyz;
    float openness = clamp(vTransfer.w, 0.0, 1.0);
    vec3 r = reflect(-worldV, worldN);

    // Sky and sun
#ifdef HALO_PROBE
    // The brightest light and the rest of it as they were worked out for this very spot, shadows and all.
    vec3 l = brightest;
    vec3 sunColour = brightestLight * Origin.w * 0.281;
#else
    vec3 l = SunDirection.xyz;
    vec3 sunColour = SunColour.rgb * SunDirection.w;
#endif
#ifdef HALO_MAP
    open = worldG;
    float seen = 1.0;
#else
    float seen = clamp((openness * 0.25 + 0.5 * dot(open, l)) / max(0.25 + 0.5 * dot(worldG, l), 0.05), 0.0, 1.0);
#endif
    float vertexNl = min(dot(worldG, l), seen);
    float facing = max(dot(worldN, l), 0.0) * smoothstep(-0.12, 0.2, dot(worldG, l));
#ifdef HALO_MAP
    facing = max(facing, stepped(dot(worldG, l)));
#endif
    vec3 sunlight = sunColour * vSkyLight;
    vec3 sky = surroundings(worldN) * openness;
    vec3 diffuse = vSkyLight * sky + sunlight * facing * seen;

    // Lamps have no direction in Minecraft: they fill evenly, a little stronger from above, and the
    // shine comes from over the viewer's shoulder so metal still reads as metal indoors.
    vec3 lampFrom = normalize(worldV + vec3(0.0, 0.9, 0.0));
    vec3 lampLight = vBlockLight;
    diffuse += lampLight * mix(0.55, 1.0, worldN.y * 0.35 + 0.65) * mix(0.35, 1.0, openness);

    // Muzzle flashes, plasma and explosions
    vec3 burst = vec3(0.0);
    vec3 burstShine = vec3(0.0);
    float shine = kindModel == 1 ? Fresnel.w : clamp(sqrt(2.0 / (NormalLobe.w + 2.0)), 0.05, 1.0);
#if defined(HALO_MAP) || defined(HALO_BLOCK)
    int lamps = min(LampCount.x, 16);
#else
    int lamps = min(LampCount.w, 16);
#endif
    for (int i = 0; i < lamps; i++) {
        vec3 to = LampPlace[i].xyz - vPosition;
        float far = length(to);
        float reach = LampPlace[i].w;
        if (far < reach) {
            float fall = beamed(i, to, far);
            vec3 d = to / max(far, 1e-3);
            burst += LampColour[i].rgb * fall * max(dot(n, d), 0.0);
            burstShine += LampColour[i].rgb * fall * phong(d, reflect(-toEye, n), 0.27 * pow(max(shine, 0.05), -2.2));
        }
    }
    diffuse += burst;

    // Shine
    float mask = 1.0;
    vec4 own = vec4(1.0);
    if (on(FLAG_SPEC_FROM_DIFFUSE)) {
        mask = albedo.a;
    }
    if (on(FLAG_SPEC_FROM_TEXTURE) || on(FLAG_MATERIAL_TEXTURE)) {
        own = linear(texture(IllumMapA, place(uv, SLOT_SPECULAR)), SLOT_SPECULAR);
        if (on(FLAG_SPEC_FROM_TEXTURE) && kindModel != 3) {
            mask = own.a;
        }
    }
    float nv = clamp(dot(worldN, worldV), 0.0, 1.0);
    vec3 specular = vec3(0.0);
    vec3 mirror = vec3(0.0);
    float alpha = on(FLAG_INVERSE) ? 1.0 - albedo.a : albedo.a;
    float mirrorRough = 0.3;
    vec3 round = surroundings(r) * openness;
    if (kindModel == 1) {
        float coefficient = SpecTint.w;
        float blend = EnvTint.w;
        float environment = Contribution.w;
        float rough = Fresnel.w;
        vec3 tint = SpecTint.rgb;
        if (on(FLAG_MATERIAL_TEXTURE)) {
            coefficient = own.r;
            rough = max(own.g, 0.05);
            tint *= mix(vec3(1.0), linear(texture(OcclusionMap, place(uv, SLOT_OCCLUSION)), SLOT_OCCLUSION).rgb, 1.0);
        }
        vec3 f0 = clamp(mix(Fresnel.rgb, albedo.rgb, blend), vec3(0.0), vec3(1.0));
        vec3 grazing = f0 + (1.0 - f0) * pow(1.0 - nv, 5.0) * (1.0 - rough * 0.6);
        vec3 area = (vSkyLight * (round + sunColour * seen * 0.35 * max(dot(r, l), 0.0))
                + lampLight * 0.8 * openness) * grazing;
        vec3 analytic = cookTorrance(worldN, worldV, l, f0, rough, vertexNl) * sunlight * seen * GLINT
                + cookTorrance(worldN, worldV, lampFrom, f0, rough, 0.5) * lampLight * 0.5
                + burstShine * f0;
        float amount = mask * coefficient;
        specular = amount * tint * (analytic * Contribution.z + area * Contribution.y);
        mirrorRough = rough;
        mirror = amount * environment * EnvTint.rgb * tint * grazing;
    } else if (kindModel == 2) {
        float lean = pow(1.0 - nv, max(Curves.x, 0.0001));
        float power = mix(NormalLobe.w, GlancingLobe.w, lean);
        vec3 tint = mix(NormalLobe.rgb, GlancingLobe.rgb, lean);
        tint = mix(tint, albedo.rgb, Curves.y);
        vec3 analytic = phong(l, r, power) * sunlight * seen * GLINT * step(0.0, dot(worldG, l))
                + phong(lampFrom, r, power) * lampLight * 0.35 + burstShine;
        vec3 area = vSkyLight * round + lampLight * 0.8 * openness;
        float amount = mask * SpecTint.w;
        specular = amount * tint * (analytic * Contribution.z + area * Contribution.y);
        mirrorRough = clamp(sqrt(2.0 / (power + 2.0)), 0.05, 1.0);
        mirror = amount * Contribution.w * EnvTint.rgb * tint;
    } else if (kindModel == 3) {
        vec3 map = own.rgb;
        float power = max(own.a * NormalLobe.w, 0.1);
        vec4 thick = linear(texture(OcclusionMap, place(uv, SLOT_OCCLUSION)), SLOT_OCCLUSION);
        vec3 analytic = phong(l, r, power) * sunlight * seen * GLINT + phong(lampFrom, r, power) * lampLight * 0.35 + burstShine;
        vec3 area = vSkyLight * round * 0.5 + lampLight * 0.4 * openness;
        specular = (analytic * Contribution.z + area * Contribution.y) * SpecTint.rgb * map;
        mirror = EnvTint.rgb * Contribution.w * map;
        mirrorRough = 1.0;
        vec3 body = diffuse * Contribution.x * DiffuseTint.rgb;
        if (Rim.w > 0.01) {
            float edge = clamp((clamp(1.0 - nv, 0.0, 1.0) - RimShape.y) / max(1.0 - RimShape.y, 0.001), 0.0, 1.0);
            vec3 rim = (sunlight * seen + lampLight * 0.5) * pow(edge, RimShape.x) * Rim.rgb * Rim.w;
            specular += rim * RimShape.z * map;
            body += rim * (1.0 - RimShape.z);
        }
        if (RimShape.w > 0.01) {
            body += thick.r * (vSkyLight * HorizonColour.rgb + lampLight) * Ambient.rgb * RimShape.w;
        }
        if (Ambient.w > 0.01) {
            vec4 under = linear(texture(IllumMapB, place(uv, SLOT_ILLUM_B)), SLOT_ILLUM_B);
            vec3 through = normalize(worldG + l * Subsurface.w * under.a);
            specular += (vSkyLight * (surroundings(through) + sunColour * max(dot(through, l), 0.0))
                    + lampLight) * 0.8 * Subsurface.rgb * Ambient.w * under.rgb * thick.r;
        }
        diffuse = body * FinalTint.rgb;
        specular *= FinalTint.rgb;
    } else if (kindModel == 4) {
        float lean = EnvTint.w + (1.0 - EnvTint.w) * pow(1.0 - nv, max(Curves.x, 0.001)) + CentreTint.w;
        float power = 0.27291 * pow(max(Fresnel.w, 0.05), -2.1973);
        vec3 analytic = phong(l, r, power) * sunlight * seen * GLINT + phong(lampFrom, r, power) * lampLight * 0.35;
        specular = (analytic * Contribution.z + (vSkyLight * round + lampLight * 0.8) * Contribution.y) * SpecTint.w * mask;
        mirror = EnvTint.rgb * SpecTint.w * lean * mask;
        mirrorRough = Fresnel.w;
        alpha = clamp(alpha + lean * SpecTint.w, 0.0, 1.0);
    }
    if (on(FLAG_ENV)) {
        vec3 shown = mirrored(r, mirrorRough * Curves.w) * vSkyLight + lampLight * (0.35 + 0.65 * max(r.y, 0.0));
        specular += mirror * shown * openness;
    }
    if (kindModel != 3) {
        diffuse *= Contribution.x;
    }

    // Glow
    vec3 glow = vec3(0.0);
    if (kindGlow == 1 || kindGlow == 8 || kindGlow == 9 || kindGlow == 7) {
        vec4 lit = linear(texture(IllumMap, place(uv, SLOT_ILLUM)), SLOT_ILLUM);
        vec3 colour = Glow.rgb;
        if (kindGlow == 9 || kindGlow == 7) {
            colour = mix(colour, vPaint0.rgb, DiffuseTint.w);
        }
        glow = lit.rgb * colour * Glow.w;
        if (kindGlow == 8) {
            glow *= lit.a;
        } else if (kindGlow == 7) {
            float full = max(lit.g * 10.0 - 9.0, 0.0);
            glow *= full + (1.0 - full) * albedo.rgb;
        }
    } else if (kindGlow == 2) {
        vec3 lit = linear(texture(IllumMap, place(uv, SLOT_ILLUM)), SLOT_ILLUM).rgb;
        glow = (lit.r * ChannelA.a * ChannelA.rgb + lit.g * ChannelB.a * ChannelB.rgb + lit.b * ChannelC.a * ChannelC.rgb) * Glow.w;
    } else if (kindGlow == 3) {
        float shape = texture(IllumMap, place(uv, SLOT_ILLUM)).a;
        float a = linear(texture(IllumMapA, place(uv, SLOT_ILLUM_A)), SLOT_ILLUM_A).r;
        float b = linear(texture(IllumMapB, place(uv, SLOT_ILLUM_B)), SLOT_ILLUM_B).r;
        float near = 1.0 - abs(a - b);
        float medium = pow(near, Thin.x);
        float sharp = pow(near, Thin.z);
        float wide = pow(near, Thin.y) - medium;
        medium -= sharp;
        glow = (ChannelA.rgb * ChannelA.a * medium + ChannelC.rgb * ChannelC.a * sharp + ChannelB.rgb * ChannelB.a * wide)
                * shape * Glow.w;
    } else if (kindGlow == 4) {
        glow = albedo.rgb * Glow.rgb * Glow.w;
        albedo.rgb = vec3(0.0);
    } else if (kindGlow == 5) {
        vec4 lit = linear(texture(IllumMap, place(uv, SLOT_ILLUM)), SLOT_ILLUM);
        vec4 fine = linear(texture(IllumMapA, place(uv, SLOT_ILLUM_A)), SLOT_ILLUM_A);
        glow = lit.rgb * fine.rgb * DETAIL * Glow.rgb * Glow.w;
    } else if (kindGlow == 6) {
        vec4 dial = texture(IllumMap, place(uv, SLOT_ILLUM));
        glow = dial.r >= 0.5 ? (Thin.w >= dial.a ? ChannelB.rgb : ChannelA.rgb) : vec3(0.0);
    } else if (kindGlow == 10) {
        vec2 lit = texture(IllumMap, place(uv, SLOT_ILLUM)).rg;
        glow = (lit.r * Glow.rgb + (1.0 - lit.r) * lit.g * ChannelA.rgb) * Glow.w;
    } else if (kindGlow == 11) {
        // One picture seen many times over, each a little deeper: what lines up along the look stands out.
        int layers = int(Thin.z);
        vec2 deeper = vec2(dot(tangent, toEye) * ChannelA.r, dot(binormal, toEye)) * Thin.x / float(layers);
        vec2 at = uv;
        vec3 sum = vec3(0.0);
        float share = 1.0;
        for (int i = 0; i < layers; i++) {
            sum += share * linear(texture(IllumMap, place(at, SLOT_ILLUM)), SLOT_ILLUM).rgb;
            at -= deeper;
            share *= Thin.w;
        }
        glow = pow(sum / float(layers), vec3(Thin.y)) * Glow.rgb * Glow.w;
    }

    if (hologram) {
        glow *= mix(vec3(1.0), vPaint0.rgb, vPaint3.a);
    }

    vec3 colour;
    if (on(FLAG_MULTIPLY)) {
        colour = albedo.rgb + glow;
    } else {
        colour = diffuse * albedo.rgb;
        if (on(FLAG_BLEND) && kindModel == 4 && !on(FLAG_PREMULTIPLIED)) {
            colour *= albedo.a;
        }
        colour += specular + glow;
    }
    if (hologram) {
        vec4 over = linear(texture(DetailMap2, place(uv, SLOT_DETAIL2)), SLOT_DETAIL2);
        vec4 fine = linear(texture(MaskMap, place(uv, SLOT_MASK)), SLOT_MASK);
        colour += over.rgb * fine.rgb * DETAIL * AlbedoColour2.rgb * AlbedoColour2.a * step(0.001, AlbedoColour2.a);
    }
    if (on(FLAG_EDGE_FADE)) {
        colour *= mix(EdgeTint.rgb, CentreTint.rgb, pow(abs(nv), EdgeTint.w));
    }

#ifdef HALO_PROBE
    vec3 left;
    vec3 added;
    haze(vPosition, left, added);
    colour = on(FLAG_MULTIPLY) ? mix(vec3(1.0), colour, left) : colour * left + (on(FLAG_ADDITIVE) ? vec3(0.0) : added * Origin.w * (on(FLAG_PREMULTIPLIED) ? alpha : 1.0));
#endif
    // What only darkens what is behind it is a share, not a light.
    colour = on(FLAG_MULTIPLY) ? pow(max(colour, vec3(0.0)), vec3(1.0 / 2.2)) : shown(colour);

    float fog = total_fog_value(vFog.x, vFog.y, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a;
    if (on(FLAG_ADDITIVE)) {
#ifdef HALO_PICTURE
        fragColor = vec4(colour, clamp(max(colour.r, max(colour.g, colour.b)), 0.0, 1.0));
#else
        fragColor = vec4(colour * (1.0 - fog), 1.0);
#endif
    } else if (on(FLAG_MULTIPLY)) {
        fragColor = vec4(mix(colour, vec3(1.0), fog), 1.0);
    } else {
        fragColor = vec4(mix(colour, FogColor.rgb, fog), on(FLAG_BLEND) ? alpha : LIT_THING);
    }
}
