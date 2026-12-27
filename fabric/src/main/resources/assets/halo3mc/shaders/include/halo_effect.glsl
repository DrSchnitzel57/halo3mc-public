#ifndef HALO_EFFECT_GLSL
#define HALO_EFFECT_GLSL

// One draw of effects. Written by FxRenderer; keep the two in step.
layout(std140) uniform HaloEffect {
    ivec4 Draw;       // first record, billboard style, albedo kind, flags
    ivec4 More;       // first picture texel, pictures, blend, gamma bits
    vec4 Quad;        // corner xy, size zw
    vec4 Fades;       // near range, near cutoff, edge range, edge cutoff
    vec4 Shape;       // curvature, depth fade in blocks, scroll of the picture xy
    vec4 Scales;      // first and last scale of a blended picture, distortion, share that glows
    vec4 Own;         // light it gives off by itself; w: how it is lit
    vec4 Place;       // scale xy and offset zw of a mark's picture
    vec4 Tint;        // rgb, how much the bright parts keep their own colour
};

const int FX_BLACK_POINT = 1;
const int FX_FOGGED = 2;
const int FX_FRAME_BLEND = 4;
const int FX_DEPTH_FADE = 8;
const int FX_HAND = 16;
const int FX_EDGE_FADE = 32;
const int FX_TINTED = 64;
const int FX_SOLID = 128;
const int FX_SIGNED = 256;

const int BLEND_OPAQUE = 0;
const int BLEND_ADD = 1;
const int BLEND_ADD_ALPHA = 2;
const int BLEND_ALPHA = 3;
const int BLEND_PREMULTIPLIED = 4;
const int BLEND_MULTIPLY = 5;
const int BLEND_MULTIPLY_TWICE = 6;
const int BLEND_INVERSE_ALPHA = 7;
const int BLEND_MULTIPLY_ADD = 8;
const int BLEND_MAXIMUM = 9;

bool has(int flag) {
    return (Draw.w & flag) != 0;
}

#endif
