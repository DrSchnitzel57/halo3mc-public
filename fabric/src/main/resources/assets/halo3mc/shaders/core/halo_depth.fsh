#version 330
#extension GL_ARB_separate_shader_objects : require

// Nothing but how far off a level's ground and walls are, so that what looks like something is only worked out for what
// is seen in the end.

#ifdef HALO_CUT
#define HALO_FRAGMENT
#include <halo3mc:halo_probe.glsl>

layout(location = 0) in vec3 vPosition;
layout(location = 2) in vec3 vNormal;
#endif

layout(location = 0) out vec4 fragColor;

void main() {
#ifdef HALO_CUT
    if (gone(vPosition - Origin.xyz, normalize(vNormal))) {
        discard;
    }
#endif
    fragColor = vec4(0.0);
}
