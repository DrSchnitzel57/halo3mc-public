#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:projection.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_effect.glsl>

uniform sampler2D BaseMap;
uniform sampler2D AlphaMap;
uniform sampler2D PaletteMap;
uniform sampler2D SceneDepth;

layout(location = 0) in vec4 vPicture;
layout(location = 1) in vec4 vColour;
layout(location = 2) in vec4 vExtra;
layout(location = 3) in vec3 vNormal;
layout(location = 4) in vec4 vPlace;
layout(location = 5) in vec4 vSquare;
layout(location = 6) in vec3 vSky;
layout(location = 7) in vec3 vLamp;
layout(location = 8) in vec2 vFog;
layout(location = 9) flat in vec4 vAcross;

layout(location = 0) out vec4 fragColor;
#ifndef BENDS
layout(location = 1) out vec4 fragGlow;
#endif

vec4 lit(vec4 c, int slot) {
    return (More.w & (1 << slot)) != 0 ? vec4(pow(c.rgb, vec3(2.2)), c.a) : c;
}

float ahead(float depth) {
    return ProjMat[3][2] / (depth + ProjMat[2][2]);
}

vec4 painted(vec2 uv) {
    int kind = Draw.z;
    vec4 base = texture(BaseMap, uv);
    if (kind >= 3 && kind <= 5) {
        vec4 c = lit(texture(PaletteMap, vec2(base.r, vExtra.y)), 2);
        if (kind == 4) {
            c.a = texture(AlphaMap, vSquare.xy).a;
        } else if (kind == 5) {
            c.a = texture(AlphaMap, uv).a;
        }
        return c;
    }
    base = lit(base, 0);
    if (kind == 1) {
        base.a = texture(AlphaMap, vSquare.xy).a;
    } else if (kind == 2) {
        base.a = texture(AlphaMap, uv).a;
    } else if (kind == 6) {
        float far = texture(AlphaMap, uv).g;
        base.a = clamp((far - 0.5) * 8.0 + 0.5, 0.0, 1.0);
        base.rgb *= base.a;
    }
    return base;
}

// Fades out what is nearly nothing first, so thin smoke goes from its rim inwards.
float remapped(float black, float a) {
    float middle = (black + 1.0) * 0.5;
    return middle * clamp((a - black) / max(middle - black, 1e-4), 0.0, 1.0) + clamp(a - middle, 0.0, 1.0);
}

#ifdef BENDS
// How far this moves what is behind it, in widths and heights of the picture: particle_render.hlsl of Halo 3.
void main() {
    ivec2 last = textureSize(SceneDepth, 0) - 1;
    float own = ahead(gl_FragCoord.z), behind = 1e9;
    if (!has(FX_HAND)) {
        behind = ahead(texelFetch(SceneDepth, min(ivec2(gl_FragCoord.xy) * 2 + 1, last), 0).r);
        if (behind < own) {
            discard;
        }
    }
    vec4 c = texture(BaseMap, vPicture.xy);
    if (vExtra.z > 0.0) {
        c = mix(c, texture(BaseMap, vPicture.zw), vExtra.z);
    }
    vec2 push = has(FX_SIGNED) ? c.xy * (255.0 / 127.0) - 128.0 / 127.0 : c.xy;
    push *= vec2(1.0, -1.0) * vColour.a * (has(FX_DEPTH_FADE) ? clamp((behind - own) / Shape.y, 0.0, 1.0) : 1.0);
    vec2 moved;
    if (has(FX_SOLID)) {
        // Its picture lies on its shape any which way; how it lies on the screen tells how far a whole one goes.
        vec2 size = vec2(last + 1) * 0.5;
        vec2 a = dFdx(vSquare.xy) * size.x, b = dFdy(vSquare.xy) * size.y;
        float whole = a.x * b.y - b.x * a.y;
        moved = abs(whole) < 1e-4 ? vec2(0.0) : vec2(b.y * push.x - b.x * push.y, a.x * push.y - a.y * push.x) / whole;
    } else {
        moved = (vAcross.xy * push.x + vAcross.zw * push.y) * 0.5 * vec2(ProjMat[0][0], ProjMat[1][1]) / max(vPlace.w, 0.1);
    }
    moved = clamp(moved * Scales.z, vec2(-0.0556, -0.1), vec2(0.0556, 0.1));
    if (dot(moved, moved) < 1e-9) {
        discard;
    }
    if (!has(FX_HAND)) {
        // Nothing that is nearer is smeared over what is behind it.
        ivec2 from = clamp(ivec2(gl_FragCoord.xy * 2.0 + moved * vec2(last)), ivec2(0), last);
        if (ahead(texelFetch(SceneDepth, from, 0).r) < own) {
            discard;
        }
    }
    fragColor = vec4(moved, 0.0, 1.0);
}
#else
void main() {
    int blend = More.z;
    if (Draw.z == 7) {
        // A glare: tinted at its rim, its own colour in the middle.
        vec3 c = lit(texture(BaseMap, vPicture.xy), 0).rgb;
        vec3 light = (pow(c, vec3(max(vExtra.y, 1e-3))) * c * vExtra.x + c * vColour.rgb) * vColour.a;
        fragColor = vec4(sqrt(max(light, vec3(0.0))), 1.0);
        fragGlow = vec4(min(light, vec3(4.0)) * 0.25, 1.0);
        return;
    }
    vec4 c = painted(vPicture.xy);
    if (vExtra.z > 0.0) {
        c = mix(c, painted(vPicture.zw), vExtra.z);
    }
    if (has(FX_TINTED)) {
        float grey = length(c.rgb) * 0.57735;
        c.rgb *= mix(Tint.rgb, vec3(1.0), Tint.w * grey);
    }
    float deep = 1.0;
    if (has(FX_DEPTH_FADE)) {
#ifdef THIN
        ivec2 at = min(ivec2(gl_FragCoord.xy) * 2 + 1, textureSize(SceneDepth, 0) - 1);
#else
        ivec2 at = ivec2(gl_FragCoord.xy);
#endif
        float scene = ahead(texelFetch(SceneDepth, at, 0).r);
        deep = clamp((scene - ahead(gl_FragCoord.z)) / Shape.y, 0.0, 1.0);
    }
    c.a *= deep;
    if (has(FX_BLACK_POINT)) {
        c.a = remapped(vExtra.x, c.a);
    }
    c *= vColour;
    if (blend != BLEND_ADD && c.a <= 0.002 && blend != BLEND_OPAQUE && blend != BLEND_INVERSE_ALPHA && blend != BLEND_MAXIMUM) {
        discard;
    }
    if (Own.w > 0.5) {
        vec3 n = normalize(vNormal);
        vec3 sun = SunColour.rgb * SunDirection.w;
        vec3 round = mix(GroundColour.rgb, SkyColour.rgb, 0.65);
        vec3 even = vSky * (round + sun * 0.4) + vLamp;
        if (Own.w > 2.5) {
            // Painted on a block: it gets the same light and shade as the block's own face.
            float shade = abs(n.y) > 0.5 ? (n.y > 0.0 ? 1.0 : 0.5) : abs(n.z) > 0.5 ? 0.8 : 0.6;
            c.rgb *= pow(vSky + vLamp, vec3(1.0 / 1.1)) * shade * shade;
        } else if (Own.w > 1.5) {
            if (!has(FX_SOLID) && dot(n, vPlace.xyz) > 0.0) {
                n = -n;
            }
            vec3 above = mix(GroundColour.rgb, SkyColour.rgb, n.y * 0.5 + 0.5);
            vec3 shaped = vSky * (above + sun * max(dot(n, SunDirection.xyz), 0.0)) + vLamp * (0.75 + 0.25 * n.y);
            c.rgb *= mix(even, shaped, has(FX_SOLID) ? 1.0 : c.a);
        } else {
            c.rgb *= even;
        }
    }
    float fog = total_fog_value(vFog.x, vFog.y, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart,
            FogRenderDistanceEnd) * FogColor.a;
    if (blend == BLEND_MULTIPLY) {
        fragColor = vec4(mix(mix(vec3(1.0), sqrt(max(c.rgb, vec3(0.0))), c.a), vec3(1.0), fog), 1.0);
        fragGlow = fragColor;
        return;
    }
    if (blend == BLEND_MULTIPLY_TWICE) {
        vec3 twice = mix(vec3(0.5), c.rgb, vColour.a);
        fragColor = vec4(mix(twice, vec3(0.5), fog), 1.0);
        fragGlow = vec4(0.5);
        return;
    }
    c.rgb += Own.rgb;
    vec3 light = max(c.rgb, vec3(0.0));
    vec3 shown = sqrt(light);
    vec3 glow = max(min(light, vec3(4.0)) - 0.7, vec3(0.0)) * Scales.w;
    if (blend == BLEND_PREMULTIPLIED) {
        shown = mix(shown, FogColor.rgb, fog) * c.a;
        fragColor = vec4(shown, c.a);
        fragGlow = vec4(glow * c.a * (1.0 - fog), c.a);
    } else if (blend == BLEND_ALPHA || blend == BLEND_OPAQUE || blend == BLEND_INVERSE_ALPHA) {
        fragColor = vec4(mix(shown, FogColor.rgb, fog), c.a);
        fragGlow = vec4(glow * (1.0 - fog), c.a);
    } else {
        fragColor = vec4(shown * (1.0 - fog), c.a);
        fragGlow = vec4(glow * (1.0 - fog), c.a);
    }
}
#endif
