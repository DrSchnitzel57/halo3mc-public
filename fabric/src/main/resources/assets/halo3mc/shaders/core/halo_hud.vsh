#version 330
#extension GL_ARB_separate_shader_objects : require

// The HUD is painted on the inside of a visor: a small patch of a sphere, seen from close behind it.

layout(std140) uniform HudSheet {
    vec4 Sheet;   // width and height, how far behind the patch the eye is, how much nearer a step in depth brings it
    vec4 Patch;   // how far the patch reaches either way, and what brings its corners to those of the picture
    vec4 Window;  // the picture's size
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 ColourA;
layout(location = 3) in vec4 ColourB;
layout(location = 4) in vec4 ColourC;
layout(location = 5) in vec4 ColourD;
layout(location = 6) in vec4 ColourE;
layout(location = 7) in vec4 Values;
layout(location = 8) in vec3 More;

layout(location = 0) out vec2 vAt;
layout(location = 1) flat out vec4 vA;
layout(location = 2) flat out vec4 vB;
layout(location = 3) flat out vec4 vC;
layout(location = 4) flat out vec4 vD;
layout(location = 5) flat out vec4 vE;
layout(location = 6) flat out vec4 vValues;
layout(location = 7) flat out vec3 vMore;

void main() {
    vAt = UV0;
    vA = ColourA;
    vB = ColourB;
    vC = ColourC;
    vD = ColourD;
    vE = ColourE;
    vValues = Values;
    vMore = More;
    vec2 share = Position.xy / Sheet.xy * 2.0 - 1.0;
    vec3 way = normalize(vec3(share.x * Patch.x, -share.y * Patch.y, 1.0));
    way *= 1.0 + Position.z * Sheet.w;
    vec2 seen = way.xy / max(way.z + Sheet.z, 0.00001);
    gl_Position = vec4(seen * Patch.zw, 0.0, 1.0);
}
