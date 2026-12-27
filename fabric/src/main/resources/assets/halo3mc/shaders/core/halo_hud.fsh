#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 vAt;
layout(location = 1) flat in vec4 vA;
layout(location = 2) flat in vec4 vB;
layout(location = 3) flat in vec4 vC;
layout(location = 4) flat in vec4 vD;
layout(location = 5) flat in vec4 vE;
layout(location = 6) flat in vec4 vValues;
layout(location = 7) flat in vec3 vMore;

uniform sampler2D Picture;

layout(location = 0) out vec4 fragColor;

const int SIMPLE = 0, METER = 1, TEXT = 2, SHIELD = 3, GRADIENT = 4, CROSSHAIR = 5, RADIAL = 6, MEDAL = 7, WAYPOINT = 8,
        SENSOR = 9, SOLID = 10, ONE_COLOUR = 11, LETTERS = 12, HIT = 13, PICTURE = 14, ADDED = 15, BLURRED = 16;

// Rounds in the magazine: each has its own step of blue, and shows full or spent.
vec4 meter(vec2 at) {
    vec4 t = texelFetch(Picture, clamp(ivec2(at * vec2(textureSize(Picture, 0))), ivec2(0), textureSize(Picture, 0) - 1), 0);
    if (255.0 * t.b - vValues.x < 0.5) {
        return vec4(mix(vB.rgb, vA.rgb, t.g), t.a * vValues.z);
    }
    return vec4(mix(vC.rgb, vD.rgb, vValues.y), t.a * mix(vValues.w, vValues.z, vValues.y));
}

// What is left, with what was just lost burning off its end.
vec4 shield(vec2 at) {
    vec4 t = texture(Picture, at);
    float here = 255.0 * at.x;
    float left = vValues.x;
    float before = vValues.y;
    float flashing = vMore.x;
    if (here > before) {
        return vec4(mix(vD.rgb, vE.rgb, flashing), t.a * mix(vValues.w, 1.0, flashing));
    }
    float lost = here <= left ? 0.0 : clamp((here - left) / max(0.25 * (before - left), 0.0001), 0.0, 1.0);
    return vec4(mix(mix(vA.rgb, vB.rgb, t.g), vC.rgb, lost), t.a * mix(1.0, vValues.z, lost));
}

// Heat and charge: brightest at the end it has reached.
vec4 gradient(vec2 at) {
    vec4 t = texture(Picture, at);
    float here = vMore.x * at.x;
    float edge = vValues.x;
    float width = max(vValues.y, 0.0001);
    if (here > edge) {
        return vec4(vD.rgb, t.a * vValues.w);
    }
    float late = max(0.0, width * 0.25 - (vMore.x - edge));
    float near = pow(clamp((here - (edge - width + late)) / width, 0.0, 1.0), 4.0);
    return vec4(mix(vA.rgb, vB.rgb, t.g) + vC.rgb * near, t.a * mix(1.0, vValues.z, near));
}

vec4 radial(vec2 at) {
    vec4 t = texture(Picture, at);
    float turn = 6.2831853 - (atan(at.x - 0.5, at.y - 0.5) + 3.14159265);
    return vec4(t.rgb * vA.rgb, vValues.x * 6.2831853 < turn ? 0.0 : t.a);
}

// Where a hit came from: a glow at the edge of the picture, honeycombed.
vec4 hit(vec2 at) {
    float size = vValues.z;
    float near = 0.5 - 0.5 * cos(max(0.0, 1.0 - distance(at, vValues.xy) / size) * 3.14159265);
    float alpha = min(mix(vMore.x, vA.a, near), 0.3);
    vec4 comb = texture(Picture, gl_FragCoord.xy / vValues.w);
    return vec4(vA.rgb * comb.rgb, alpha * comb.a);
}

vec4 one(vec2 at, int kind) {
    if (kind == METER) return meter(at);
    if (kind == SHIELD) return shield(at);
    if (kind == GRADIENT) return gradient(at);
    if (kind == RADIAL) return radial(at);
    return texture(Picture, at);
}

void main() {
    int kind = int(vMore.z + 0.5);
    vec4 c;
    if (kind == SOLID) {
        c = vA;
    } else if (kind == LETTERS) {
        c = vec4(mix(vA.rgb, vB.rgb, clamp(vValues.y, 0.0, 1.0)), texture(Picture, vAt).r);
    } else if (kind == HIT) {
        c = hit(vAt);
    } else if (kind == PICTURE || kind == ADDED) {
        c = texture(Picture, vAt) * vec4(vA.rgb, 1.0);
    } else if (kind == BLURRED) {
        vec2 at = gl_FragCoord.xy / vValues.xy;
        c = vec4(pow(texture(Picture, at).rgb * 0.25, vec3(1.0 / 2.2)) * vA.rgb, 1.0);
    } else {
        // Four looks at every pixel, as the original does.
        vec2 dx = dFdx(vAt) * 0.25;
        vec2 dy = dFdy(vAt) * 0.25;
        c = (one(vAt - dx + dy, kind) + one(vAt - dx - dy, kind) + one(vAt + dx - dy, kind) + one(vAt + dx + dy, kind)) * 0.25;
        if (kind == SIMPLE) {
            vec3 ground = mix(mix(vB.rgb, vA.rgb, c.g), vD.rgb, vValues.x);
            c = vec4(ground + vC.rgb * c.b, c.a);
        } else if (kind == CROSSHAIR) {
            c.rgb = vValues.x >= 1.0 ? vB.rgb : vValues.x <= -1.0 ? vC.rgb : vA.rgb;
        } else if (kind == WAYPOINT || kind == SENSOR) {
            c.rgb *= vA.rgb;
        } else if (kind == TEXT) {
            c.rgb = mix(vA.rgb, vB.rgb, clamp(vValues.y, 0.0, 1.0));
        } else if (kind == ONE_COLOUR) {
            float tint = 2.0 * c.g;
            vec3 base = vA.rgb * mix(vA.rgb, vec3(1.0), min(1.0, tint)) + vA.rgb * (max(1.0, tint) - 1.0);
            // How much, out of how many; how much of what is missing shows; how far its end glows.
            float here = vValues.y * vAt.x;
            float from = vValues.x - vMore.x * vValues.y;
            if (here > vValues.x) {
                c.a *= mix(1.0, vValues.w * 0.5, c.b);
            } else {
                base += pow(max(0.0, (here - from) / max(vValues.x - from, 0.0001)) * c.b, 16.0);
            }
            c.rgb = base;
        }
    }
    // The artists picked their colours by eye; from here on they are light.
    float a = clamp(c.a * vMore.y, 0.0, 1.0);
#ifdef FLAT
    fragColor = vec4(clamp(c.rgb, 0.0, 1.0) * a, kind == ADDED ? 0.0 : a);
#else
    fragColor = vec4(pow(clamp(c.rgb, 0.0, 1.0), vec3(2.2)) * a, a);
#endif
}
