#ifndef HALO_SKIN_GLSL
#define HALO_SKIN_GLSL

// The corners and bones of a Halo model for shaders that draw it once more. Fed by Reskin.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Normal;
layout(location = 3) in vec4 Tangent;
layout(location = 4) in uvec4 Bones;
layout(location = 5) in vec4 Weights;
layout(location = 6) in vec4 Transfer;

uniform samplerBuffer HaloScene;

// Where this corner is from the camera, and which way it faces.
void skin(int first, out vec3 at, out vec3 normal) {
    vec4 r0 = vec4(0.0);
    vec4 r1 = vec4(0.0);
    vec4 r2 = vec4(0.0);
    for (int i = 0; i < 4; i++) {
        float w = Weights[i];
        if (w > 0.0) {
            int bone = first + int(Bones[i]) * 3;
            r0 += texelFetch(HaloScene, bone) * w;
            r1 += texelFetch(HaloScene, bone + 1) * w;
            r2 += texelFetch(HaloScene, bone + 2) * w;
        }
    }
    vec4 p = vec4(Position, 1.0);
    at = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
    normal = normalize(vec3(dot(r0.xyz, Normal.xyz), dot(r1.xyz, Normal.xyz), dot(r2.xyz, Normal.xyz)));
}

#endif
