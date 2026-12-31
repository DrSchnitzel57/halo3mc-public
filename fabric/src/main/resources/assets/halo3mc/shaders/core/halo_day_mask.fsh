#version 330
#extension GL_ARB_separate_shader_objects : require

// How much of the sun gets to each place Minecraft has drawn, and how open the sky is above it, half as wide and high as the picture.
// The land is a field of columns: where the uppermost thing of each ends and begins, where the ground below it is, and its sky light.

#include <minecraft:projection.glsl>
#include <halo3mc:halo_frame.glsl>

layout(std140) uniform HaloDay {
    vec4 Eye;       // the camera in the field of columns, y as it is in the world; w: how wide the field is
    vec4 Force;     // x: how much of all this, y: how far the field is known, z: how wide the sun is, w: how high the clouds are
};

uniform sampler2D SceneDepth;
uniform sampler2D Field;

layout(location = 0) out vec4 fragColor;

ivec2 last;

vec3 place(ivec2 at) {
    float depth = texelFetch(SceneDepth, clamp(at, ivec2(0), last), 0).r;
    float ahead = min(ProjMat[3][2] / max(depth + ProjMat[2][2], 1e-6), 1e4);
    vec2 flat_ = (vec2(at) + 0.5) / vec2(last + 1) * 2.0 - 1.0;
    return vec3((flat_.x + ProjMat[2][0]) / ProjMat[0][0] * ahead, (flat_.y + ProjMat[2][1]) / ProjMat[1][1] * ahead, -ahead);
}

vec4 column(ivec2 at) {
    return texelFetch(Field, at & (int(Eye.w) - 1), 0);
}

// Along the way to the sun, column by column.
float sunlit(vec3 p, vec3 way) {
    float along = max(length(way.xz), 1e-4);
    vec2 inverse = 1.0 / max(abs(way.xz), vec2(1e-5));
    ivec2 step_ = ivec2(way.x < 0.0 ? -1 : 1, way.z < 0.0 ? -1 : 1);
    ivec2 c = ivec2(floor(p.xz));
    vec2 next = vec2(step_.x > 0 ? float(c.x + 1) - p.x : p.x - float(c.x), step_.y > 0 ? float(c.y + 1) - p.z : p.z - float(c.y)) * inverse;
    float t = 0.0, soft = 1.0;
    for (int i = 0; i < 44; i++) {
        vec4 h = column(c);
        float end = min(next.x, next.y);
        float low = p.y + way.y * t, high = p.y + way.y * end;
        // What he stands on or in does not shade him: slabs, stairs and snow are lower than their block.
        bool own = i == 0 && p.y > h.x - 1.05 && p.y > h.y;
        if (!own && (low < h.x && high > h.y || low < h.z)) {
            return 0.0;
        }
        if (!own && low >= h.x) {
            soft = min(soft, (low - h.x) / max((t + end) * 0.5 * Force.z, 0.02));
        }
        if (low > 330.0 || t * along > 80.0) {
            break;
        }
        t = end;
        if (next.x < next.y) {
            next.x += inverse.x;
            c.x += step_.x;
        } else {
            next.y += inverse.y;
            c.y += step_.y;
        }
    }
    return smoothstep(0.0, 1.0, soft);
}

float grain(vec2 at) {
    return fract(52.9829189 * fract(dot(at, vec2(0.06711056, 0.00583715))));
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy) * 2;
    last = textureSize(SceneDepth, 0) - 1;
    if (texelFetch(SceneDepth, min(at, last), 0).r <= 0.0) {
        fragColor = vec4(1.0, 0.0, 0.0, 1.0);
        return;
    }
    vec3 here = place(at);
    mat3 turn = mat3(ViewToWorld0.xyz, ViewToWorld1.xyz, ViewToWorld2.xyz);
    vec3 l = here - place(at - ivec2(1, 0)), r = place(at + ivec2(1, 0)) - here;
    vec3 d = here - place(at - ivec2(0, 1)), u = place(at + ivec2(0, 1)) - here;
    vec3 n = turn * normalize(cross(abs(l.z) < abs(r.z) ? l : r, abs(d.z) < abs(u.z) ? d : u));
    vec3 rel = turn * here;
    float off = max(abs(rel.x), abs(rel.z));
    float known = 1.0 - smoothstep(Force.y - 24.0, Force.y, off);
    vec3 p = rel + Eye.xyz + n * (0.05 + 0.002 * length(here));
    vec4 h = column(ivec2(floor(p.xz)));
    // Under the open sky, or as open as the light on the ground says; far below that nothing of the day is left.
    float open = p.y > h.x - 1.05 && p.y > h.y - 0.05 ? 1.0 : p.y > h.z - 1.6 ? smoothstep(0.15, 0.8, h.w) : smoothstep(0.35, 1.0, h.w) * clamp(1.0 - (h.z - p.y) * 0.25, 0.0, 1.0);
    open = mix(1.0, open, known); // far away everything counts as under the open sky
    float sun = 1.0;
    if (open > 0.0 && known > 0.0 && dot(n, SunDirection.xyz) > -0.05) {
        // Four looks at different places of the sun, turned from pixel to pixel; what is noise here is soft in the picture.
        float a = grain(gl_FragCoord.xy) * 6.2831853;
        vec3 side = normalize(cross(SunDirection.xyz, vec3(0.0, 0.0, 1.0))), up = cross(side, SunDirection.xyz);
        sun = 0.0;
        for (int i = 0; i < 4; i++) {
            float b = a + float(i) * 1.5707963, wide = Force.z * (i % 2 == 0 ? 0.9 : 0.45);
            vec3 way = normalize(SunDirection.xyz + (side * cos(b) + up * sin(b)) * wide);
            way.y = max(way.y, 0.04);
            sun += 0.25 * sunlit(p, way);
        }
    }
    fragColor = vec4(mix(1.0, sun, known), open, 0.0, 1.0);
}
