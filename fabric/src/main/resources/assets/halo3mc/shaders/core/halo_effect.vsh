#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <halo3mc:halo_frame.glsl>
#include <halo3mc:halo_effect.glsl>

// Halo particles: every record in HaloScene is one, turned to the camera here. Solid ones come with
// the points of their shape instead.

#ifdef SOLID
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec3 Normal;
#endif

uniform samplerBuffer HaloScene;
uniform sampler2D Sampler2;

layout(location = 0) out vec4 vPicture;    // uv of this picture and of the next
layout(location = 1) out vec4 vColour;
layout(location = 2) out vec4 vExtra;      // black point, palette, share of the next picture, 0
layout(location = 3) out vec3 vNormal;
layout(location = 4) out vec4 vPlace;      // position from the camera, distance ahead
layout(location = 5) out vec4 vSquare;     // uv over the whole square, 0, 0
layout(location = 6) out vec3 vSky;
layout(location = 7) out vec3 vLamp;
layout(location = 8) out vec2 vFog;
layout(location = 9) flat out vec4 vAcross; // how far u and v go across and up the picture, for bending it

const float PI = 3.14159265;

vec3 safe(vec3 v, vec3 other) {
    float l = dot(v, v);
    return l > 1e-12 ? v * inversesqrt(l) : other;
}

mat3 around(vec3 axis, float angle) {
    float s = sin(angle);
    float c = cos(angle);
    vec3 a = (1.0 - c) * axis;
    return mat3(a * axis.x + vec3(c, axis.z * s, -axis.y * s),
                a * axis.y + vec3(-axis.z * s, c, axis.x * s),
                a * axis.z + vec3(axis.y * s, -axis.x * s, c));
}

vec2 pictured(vec4 frame, vec2 uv, float scale) {
    vec2 corner = frame.xy + 0.5 * (1.0 - scale) * frame.zw;
    return uv * frame.zw * scale + Shape.zw * abs(frame.zw) + corner;
}

void main() {
#ifdef SOLID
    int record = Draw.x + gl_InstanceIndex * 5;
#else
    int record = Draw.x + (gl_VertexIndex / 4) * 5;
    int corner = gl_VertexIndex & 3;
#endif
    vec4 head = texelFetch(HaloScene, record);
    vec4 along = texelFetch(HaloScene, record + 1);
    vec4 colour = texelFetch(HaloScene, record + 2);
    vec4 more = texelFetch(HaloScene, record + 3);
    vec4 second = texelFetch(HaloScene, record + 4);
    vec3 at = head.xyz;
    float size = head.w;
    int bits = int(second.w);

    vec3 right = ViewToWorld0.xyz;
    vec3 up = ViewToWorld1.xyz;
    vec3 ahead = -ViewToWorld2.xyz;

    // The square's own two directions. Halo's x, y and z are our -z, -x and y.
    vec3 b0;
    vec3 b1;
    int style = Draw.y;
    if (style == 0) {
        b0 = right;
        b1 = up;
    } else if (style == 1) {
        vec3 eye = normalize(at);
        b0 = normalize(cross(eye, abs(eye.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, -1.0)));
        b1 = normalize(cross(b0, eye));
    } else if (style == 2) {
        b0 = safe(along.xyz, up);
        b1 = safe(cross(b0, at), right);
    } else if (style == 3) {
        vec3 motion = safe(along.xyz, vec3(0.0, 1.0, 0.0));
        b0 = normalize(cross(motion, abs(motion.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, -1.0)));
        b1 = cross(motion, b0);
    } else if (style == 4) {
        b0 = vec3(0.0, 1.0, 0.0);
        b1 = safe(cross(b0, at), right);
    } else if (style == 6) {
        b0 = safe(along.xyz, vec3(0.0, 1.0, 0.0));
        b1 = safe(cross(b0, at), right);
    } else if (style == 7) {
        b0 = safe(along.xyz, vec3(0.0, 0.0, -1.0));
        b1 = safe(second.xyz, vec3(-1.0, 0.0, 0.0));
    } else if (style == 9) {
        b0 = safe(along.xyz, vec3(0.0, 0.0, -1.0));
        b1 = normalize(cross(abs(b0.z) < 0.99 ? vec3(0.0, 0.0, -1.0) : vec3(0.0, 1.0, 0.0), b0));
    } else {
        b0 = vec3(0.0, 0.0, -1.0);
        b1 = vec3(-1.0, 0.0, 0.0);
    }
    vec3 b2 = cross(b0, b1);

    vec3 point;
    vec2 uv;
    vec3 normal;
    float angle = more.x * 2.0 * PI;
#ifdef SOLID
    // A solid one tumbles about its axis; its shape is already in our axes, and the frame is Halo's.
    vec3 local = vec3(-Position.z, -Position.x, Position.y);
    vec3 face = vec3(-Normal.z, -Normal.x, Normal.y);
    local.x *= along.w;
    mat3 turn = around(safe(second.xyz, vec3(0.0, 1.0, 0.0)), angle);
    point = turn * (b0 * local.x + b1 * local.y + b2 * local.z);
    normal = normalize(turn * (b0 * face.x + b1 * face.y + b2 * face.z));
    uv = UV0;
#else
    vec2 square = vec2(corner == 1 || corner == 2 ? 1.0 : 0.0, corner >= 2 ? 1.0 : 0.0);
    vec2 plane = square * Quad.zw + Quad.xy;
    plane.x *= along.w;
    float s = sin(angle);
    float c = cos(angle);
    vec3 r0 = b0 * c + b1 * s;
    vec3 r1 = b1 * c - b0 * s;
    point = r0 * plane.x + r1 * plane.y;
    normal = b2;
    float bend = tan(Shape.x * PI * 0.4995);
    if (bend > 0.0) {
        normal = b2 + normalize(bend * point + vec3(1e-6));
    }
    uv = square;
#endif
    vec3 world = at + point * size;
    float depth = dot(world, ahead);

    vec2 whole = uv;
    if ((bits & 1) != 0) {
        uv.x = 1.0 - uv.x;
    }
    if ((bits & 2) != 0) {
        uv.y = 1.0 - uv.y;
    }
    vSquare = vec4(uv, whole);
#ifdef SOLID
    vPicture = vec4(uv, uv);
    float blend = 0.0;
#else
    int pictures = max(More.y, 1);
    int one = int(mod(floor(more.w), float(pictures)));
    vec4 frame = texelFetch(HaloScene, More.x + one);
    float blend = 0.0;
    if (has(FX_FRAME_BLEND) && pictures > 1) {
        blend = fract(more.w);
        vec4 next = texelFetch(HaloScene, More.x + (one + 1) % pictures);
        vPicture = vec4(pictured(frame, uv, 1.0 / mix(Scales.x, Scales.y, (1.0 + blend) * 0.5)),
                pictured(next, uv, 1.0 / mix(Scales.x, Scales.y, blend * 0.5)));
    } else {
        vec2 shown = pictured(frame, uv, 1.0);
        vPicture = vec4(shown, shown);
    }
#endif

    float alpha = colour.a;
    if (!has(FX_HAND) && Fades.x > 0.0) {
        alpha *= clamp((depth - Fades.y) / Fades.x, 0.0, 1.0);
    }
    if (has(FX_EDGE_FADE)) {
        float lean = PI * 0.5 - acos(min(abs(dot(normalize(world), normalize(normal))), 1.0));
        alpha *= clamp((lean - Fades.w) / max(Fades.z, 1e-3), 0.0, 1.0);
    }
    vColour = vec4(colour.rgb, alpha);
    vExtra = vec4(more.z, more.y, blend, 0.0);
    vNormal = normal;
    vPlace = vec4(world, depth);
#ifdef SOLID
    vAcross = vec4(0.0);
#else
    vAcross = vec4(dot(r0, right), dot(r0, up), dot(r1, right), dot(r1, up)) * size * vec4(Quad.zz, Quad.ww);
#endif

    ivec2 light = ivec2((bits >> 4) & 15, (bits >> 8) & 15) * 16;
    vec3 both = pow(sample_lightmap(Sampler2, light).rgb, vec3(2.2));
    vec3 lamp = pow(sample_lightmap(Sampler2, ivec2(light.x, 0)).rgb, vec3(2.2));
    vLamp = lamp;
    vSky = max(both - lamp, vec3(0.0));
    vFog = vec2(fog_spherical_distance(world), fog_cylindrical_distance(world));
    if (alpha <= 0.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
    } else {
        gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);
    }
}
