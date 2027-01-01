#ifndef HALO_FRAME_GLSL
#define HALO_FRAME_GLSL

// The frame's light. Written by HaloLighting.
layout(std140) uniform HaloFrame {
    vec4 SunDirection;    // towards the sun or moon; w: strength 0..1
    vec4 SunColour;       // light on a surface facing it, for full sky light; w of these three: the hue of Minecraft's daylight
    vec4 SkyColour;       // light from straight up
    vec4 HorizonColour;
    vec4 GroundColour;
    vec4 ViewToWorld0;    // columns
    vec4 ViewToWorld1;
    vec4 ViewToWorld2;
    ivec4 LampCount;      // y: what is drawn has to say that these lamps shine on it already; w: with those that shine on figures alone
    vec4 LampPlace[16];   // relative to the camera; w: reach in blocks
    vec4 LampColour[16];  // w: how slowly it gets weaker, in square blocks
    vec4 LampWay[16];     // the way a spotlight points; w: how narrow it is, below 0 with a flashlight's glass, 0 for a bulb
};

// How far a place is from the middle of a spotlight's beam: 0 in it, 1 at its edge.
float aside(int i, vec3 to, float far) {
    float ahead = -dot(to, LampWay[i].xyz);
    return ahead <= 0.0 ? 2.0 : sqrt(max(far * far - ahead * ahead, 0.0)) / ahead * abs(LampWay[i].w);
}

// How much of a lamp's light gets to a place that is so far from it, by Halo's own measure; its beam is left out.
float gets(int i, float far) {
    float soft = LampColour[i].w, end = 1.0 / (soft + LampPlace[i].w * LampPlace[i].w);
    return clamp((1.0 / (soft + far * far) - end) / (1.0 / soft - end), 0.0, 1.0);
}

float beamed(int i, vec3 to, float far) {
    if (LampWay[i].w == 0.0) {
        return gets(i, far);
    }
    float off = aside(i, to, far);
    return off >= 1.0 ? 0.0 : gets(i, far) * pow(1.0 - off * off, LampWay[i].w < 0.0 ? 2.0 : 0.7);
}

// What a solid thing leaves in the alpha of the picture; halo_cast.fsh reads it.
#define LIT (LampCount.y == 1 ? 0.5 : 1.0)
#define LIT_THING (LampCount.y == 1 ? 0.25 : 1.0)

#endif
