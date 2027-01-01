#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_effect.glsl>

// Ribbons, beams, glows, glares and marks: worked out on the processor, corner by corner.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Colour;
layout(location = 3) in vec2 Extra;
layout(location = 4) in vec3 Normal;
layout(location = 5) in vec2 Light;

uniform sampler2D Sampler2;

layout(location = 0) out vec4 vPicture;
layout(location = 1) out vec4 vColour;
layout(location = 2) out vec4 vExtra;
layout(location = 3) out vec3 vNormal;
layout(location = 4) out vec4 vPlace;
layout(location = 5) out vec4 vSquare;
layout(location = 6) out vec3 vSky;
layout(location = 7) out vec3 vLamp;
layout(location = 8) out vec2 vFog;
layout(location = 9) flat out vec4 vAcross;

#ifdef THROUGH
uniform sampler2D SceneDepth;

float ahead(float depth) {
    return min(ProjMat[3][2] / max(depth + ProjMat[2][2], 1e-6), 1e5);
}

// How much of a small disc about the point a glare comes from is in sight: whatever stands before it, blocks, machines or hands, hides
// that much of the glare. The point itself comes where others have their normal, and how large it is where they have the light of lamps: a lamp on a
// helmet hides behind the head that wears it, a headlight may sit deep in its housing.
float seen(vec3 point, float large) {
    if (point == vec3(0.0)) {
        return 1.0; // in his own hands
    }
    vec4 clip = ProjMat * ModelViewMat * vec4(point, 1.0);
    float own = dot(point, -ViewToWorld2.xyz);
    if (clip.w <= 0.0 || own <= 0.05) {
        return 0.0;
    }
    ivec2 size = textureSize(SceneDepth, 0);
    vec2 middle = (clip.xy / clip.w * 0.5 + 0.5) * vec2(size);
    float wide = clamp(min(0.3, large * 0.6) * abs(ProjMat[1][1]) * 0.5 * float(size.y) / own, 2.0, float(size.y) * 0.05);
    float open = 0.0;
    float all = 0.0;
    for (int i = 0; i < 24; i++) {
        float turn = float(i) * 2.39996;
        ivec2 at = ivec2(middle + vec2(cos(turn), sin(turn)) * wide * sqrt((float(i) + 0.5) / 24.0));
        if (at.x < 0 || at.y < 0 || at.x >= size.x || at.y >= size.y) {
            continue;
        }
        all += 1.0;
        // What carries the light may surround it a little.
        open += ahead(texelFetch(SceneDepth, at, 0).r) > own - clamp(large * 0.5, 0.04, 0.45) ? 1.0 : 0.0;
    }
    return all < 1.0 ? 1.0 : open / all;
}
#endif

void main() {
    vPicture = vec4(UV0, UV0);
    vColour = Colour;
    vExtra = vec4(Extra, 0.0, 0.0);
    vNormal = Normal;
#ifdef THROUGH
    float share = seen(Normal, Light.x);
    vColour.a *= share * share * (3.0 - 2.0 * share);
    vNormal = vec3(0.0, 1.0, 0.0);
#endif
    vPlace = vec4(Position, dot(Position, -ViewToWorld2.xyz));
    vSquare = vec4(UV0, UV0);
    vAcross = vec4(0.0);
#ifdef THROUGH
    ivec2 light = ivec2(0, int(Light.y * 16.0 + 0.5));
#else
    ivec2 light = ivec2(Light * 16.0 + 0.5);
#endif
    vec3 both = pow(sample_lightmap(Sampler2, light).rgb, vec3(2.2));
    vec3 lamp = pow(sample_lightmap(Sampler2, ivec2(light.x, 0)).rgb, vec3(2.2));
    vLamp = lamp;
    vSky = max(both - lamp, vec3(0.0));
    vFog = vec2(fog_spherical_distance(Position), fog_cylindrical_distance(Position));
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
