#ifndef HALO_MATERIAL_GLSL
#define HALO_MATERIAL_GLSL

// One draw's material. Written by HaloMaterial.write; keep the two in step.
layout(std140) uniform HaloMaterial {
    ivec4 Draw;           // first instance record, flags, kinds (albedo | model << 8 | glow << 16 | hologram << 24), gamma bits
    vec4 Xform[12];       // scale xy, offset zw per texture slot
    vec4 AlbedoColour;
    vec4 AlbedoColour2;
    vec4 AlbedoColour3;
    vec4 Contribution;    // diffuse, area specular, analytic specular, environment
    vec4 SpecTint;        // rgb, specular coefficient
    vec4 Fresnel;         // rgb, roughness
    vec4 EnvTint;         // rgb, albedo blend (glass: fresnel coefficient)
    vec4 NormalLobe;      // rgb, power
    vec4 GlancingLobe;    // rgb, power
    vec4 Curves;          // fresnel steepness, albedo tint blend, bump detail, environment roughness scale
    vec4 Glow;            // rgb, intensity
    vec4 ChannelA;
    vec4 ChannelB;
    vec4 ChannelC;
    vec4 Thin;            // medium, wide, sharp, meter value
    vec4 Rim;             // rgb, coefficient
    vec4 RimShape;        // power, start, transition, ambient coefficient
    vec4 Ambient;         // rgb, subsurface coefficient
    vec4 Subsurface;      // rgb, propagation bias
    vec4 FinalTint;       // rgb, height scale
    vec4 DiffuseTint;     // rgb, share of the glow that takes the paint
    vec4 EdgeTint;        // rgb, power
    vec4 CentreTint;      // rgb, fresnel bias
};

const int SLOT_BASE = 0;
const int SLOT_DETAIL = 1;
const int SLOT_DETAIL2 = 2;
const int SLOT_MASK = 3;
const int SLOT_BUMP = 4;
const int SLOT_BUMP_DETAIL = 5;
const int SLOT_ILLUM = 6;
const int SLOT_ILLUM_A = 7;
const int SLOT_ILLUM_B = 8;
const int SLOT_ALPHA = SLOT_DETAIL2;       // these two pairs are never used together
const int SLOT_SPECULAR = SLOT_ILLUM_A;
const int SLOT_OCCLUSION = 9;

const int FLAG_SPEC_FROM_DIFFUSE = 1;
const int FLAG_SPEC_FROM_TEXTURE = 2;
const int FLAG_MATERIAL_TEXTURE = 4;
const int FLAG_ENV = 8;
const int FLAG_BUMP = 16;
const int FLAG_BUMP_DETAIL = 32;
const int FLAG_ALPHA_TEST = 64;
const int FLAG_PARALLAX = 128;
const int FLAG_EDGE_FADE = 256;
const int FLAG_ADDITIVE = 512;
const int FLAG_BLEND = 1024;
const int FLAG_MULTIPLY = 2048;
const int FLAG_PREMULTIPLIED = 8192;
const int FLAG_INVERSE = 16384;

bool on(int flag) {
    return (Draw.y & flag) != 0;
}

#endif
