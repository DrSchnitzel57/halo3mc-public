#ifndef HALO_SHIMMER_GLSL
#define HALO_SHIMMER_GLSL

// How one shield shimmers. Written by Shimmer.
layout(std140) uniform HaloOwn {
    vec4 Shield;       // first bone texel, how far off the body, how much was just lost, how much there is too much
    vec4 Noise;        // scale, speed, seconds
    vec4 PlasmaOne;    // sharpness, scale, threshold
    vec4 PlasmaTwo;
    vec4 HitOne;
    vec4 HitTwo;
    vec4 HitRest;
    vec4 OverOne;
    vec4 OverTwo;
    vec4 OverRest;
};

#endif
