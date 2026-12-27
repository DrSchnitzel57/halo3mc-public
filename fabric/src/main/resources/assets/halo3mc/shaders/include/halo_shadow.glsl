#ifndef HALO_SHADOW_GLSL
#define HALO_SHADOW_GLSL

// How the light sees the world, for the shadows. Written by Shadows.
layout(std140) uniform HaloShadow {
    vec4 ShadowRight;   // across the light; w: 1 when there are any
    vec4 ShadowUp;
    vec4 ShadowAway;    // the way the light goes
    vec4 ShadowBox[2];  // of the sharp and the wide picture: its middle, 1 / half its width, blocks in a dot
    vec4 ShadowSpare;
};

#endif
