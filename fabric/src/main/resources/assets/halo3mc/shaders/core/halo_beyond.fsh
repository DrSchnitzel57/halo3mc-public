#version 330
#extension GL_ARB_separate_shader_objects : require

#include <halo3mc:halo_probe.glsl>
#include <halo3mc:halo_shown.glsl>

// What lies between the end of a level and the foot of its sky: open water that fades into the air.

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec3 vWay;

layout(location = 0) out vec4 fragColor;

const vec3 WATER = vec3(0.035, 0.115, 0.105);

void main() {
    vec3 way = normalize(vWay);
    if (way.y >= 0.0) {
        discard;
    }
    float high = max(-Origin.y - HazeShape.w, 8.0);
    float far = way.y < -1e-4 ? min(high / -way.y, 1.0e5) : 1.0e5;
    vec3 left;
    vec3 added;
    haze(way * far, left, added);
    // Water shows the more of the sky the flatter one looks at it.
    vec3 ahead = normalize(vec3(way.x, 0.02, way.z)) * 1.0e5;
    vec3 none;
    vec3 sky;
    haze(ahead, none, sky);
    float flat_ = pow(1.0 - clamp(-way.y, 0.0, 1.0), 5.0);
    vec3 light = mix(WATER * max(HazeColour.rgb, vec3(0.2)), sky, 0.02 + 0.98 * flat_ * 0.6);
    fragColor = vec4(shown((light * left + added) * Origin.w), 1.0);
}
