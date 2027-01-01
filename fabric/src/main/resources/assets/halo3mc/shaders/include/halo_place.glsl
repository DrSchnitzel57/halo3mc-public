#ifndef HALO_PLACE_GLSL
#define HALO_PLACE_GLSL

// Where something in the picture is, from the camera, by how deep it lies. Minecraft puts more than a lens into its projection: whoever is hit
// tumbles, and whoever walks sways. So all of it is undone, and not only the lens; else the light slides over the ground with every step.
vec3 placed(mat4 back, ivec2 at, ivec2 last, float depth) {
    vec4 v = back * vec4((vec2(at) + 0.5) / vec2(last + 1) * 2.0 - 1.0, max(depth, 1e-7), 1.0);
    vec3 p = v.xyz / v.w;
    return p * min(1.0, 1e4 / max(-p.z, 1e-6));
}

#endif
