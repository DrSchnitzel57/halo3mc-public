#ifndef HALO_WATER_GLSL
#define HALO_WATER_GLSL

// The numbers of one kind of water. Lengths are Halo's: one is 3.048 blocks. Written by WaterMaterial.
layout(std140) uniform HaloWater {
    ivec4 Kind;       // colour from a picture, shore (0 none, 1 painted, 2 by depth), foam (1 on crests, 2 painted), pictures stored for the eye (bits)
    ivec4 More;       // size of waves (0 all alike, 1 painted, 2 by depth), whether it mirrors, whether it has waves
    vec4 WavePlace;
    vec4 SlopePlace;
    vec4 FoamPlace;
    vec4 FoamFinePlace;
    vec4 Rise;        // how far waves move it along, across and up; w: how far off they start to smooth out
    vec4 Slopes;      // how steep along and across; how steep the fine ones are, and how much faster they go
    vec4 Heights;     // how high waves and the others are, and at which time both are
    vec4 Chop;        // forwards, backwards, sideways; w: the least that bends what is seen through it
    vec4 Fine;        // size of the fine waves; how deep before waves are whole, and before the shore ends
    vec4 Colour;      // plain colour; w: brightness of the painted one
    vec4 Shine;       // mirror, where the sun in it starts, light it takes, share seen straight down
    vec4 Murk;        // how thick, how far one sees, how much only depth counts
    vec4 Glow;        // what it gives back all ways
    vec4 FoamHow;     // from which height, how suddenly
};

const float WU = 3.048;

// One of sixteen waves laid out on a picture, and the next. dx, dy: how far the place moves from one point of the screen to the next.
vec4 wave(sampler2D sheet, vec2 at, float time, vec2 dx, vec2 dy) {
    float t = fract(time) * 16.0;
    float a = floor(t);
    float b = mod(a + 1.0, 16.0);
    vec2 in_ = (fract(at) * 128.0 + 8.0) / 576.0;
    vec2 k = vec2(128.0 / 576.0);
    vec4 one = textureGrad(sheet, in_ + vec2(mod(a, 4.0), floor(a / 4.0)) * 0.25, dx * k, dy * k);
    vec4 two = textureGrad(sheet, in_ + vec2(mod(b, 4.0), floor(b / 4.0)) * 0.25, dx * k, dy * k);
    return mix(one, two, t - a);
}

#endif
