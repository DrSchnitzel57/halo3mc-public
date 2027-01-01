#version 330
#extension GL_ARB_separate_shader_objects : require

// The sky over a Halo: air, stars, a gas giant, the sun, the ring itself and the clouds, from far to near.
// Colours are amounts of light until the very end.

layout(location = 0) in vec3 vWay;
layout(location = 0) out vec4 fragColor;

layout(std140) uniform HaloSky {
    vec4 Sun;        // towards it; how much of it is above the horizon
    vec4 Giant;      // towards the planet; its phase as an angle
    vec4 RingUp;     // from us to the middle of the ring; half its width against its radius
    vec4 RingAlong;  // the way it runs; how far off its middle line we stand
    vec4 Weather;    // cloud cover, rain, lightning, seconds
    vec4 Eye;        // where the camera is, in blocks; exposure
    vec4 Sunlight;   // the sun's light down here; how dark it is, 0 to 1
    vec4 Haze;       // what the land fades into, as shown; how high it reaches
    vec4 Dark;       // the sky without a sun; how bright the stars are
    vec4 StarsX;     // in the last places: how far below level the land ends, ahead along the ring and behind
    vec4 StarsY;
    vec4 StarsZ;
    vec4 Overhead;   // the light of the open sky; brightness of the ring
};

uniform sampler2D Air;
uniform sampler2D Land;
uniform sampler2D Peaks;
uniform sampler2D Wall;
uniform sampler2D Lights;
uniform sampler2D Cloud;
uniform sampler2D Puffs;
uniform sampler2D Wisps;
uniform sampler2D Bank;
uniform sampler2D Stars;
uniform sampler2D Nebula;
uniform sampler2D Planet;
#ifdef HALO_ROUND
uniform sampler2D Around; // the land on all sides: once round, and from straight down to sixty degrees up
#endif

const float PI = 3.14159265;

vec3 light(vec3 stored) {
    return pow(max(stored, 0.0), vec3(2.2));
}

float grey(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

/**
 * Where the sky of that direction would be if the land ended level with us. From high up it ends lower, and the
 * horizon, its haze and the foot of the ring go down with it; overhead all stays where it is.
 */
vec3 lifted(vec3 way) {
    const float TOP = 1.15;
    float dip = mix(StarsY.w, StarsX.w, smoothstep(-0.35, 0.35, dot(way, RingAlong.xyz)));
    float high = asin(clamp(way.y, -1.0, 1.0));
    float part = clamp((TOP - high) / (TOP + dip), 0.0, 1.0);
    float now = high >= -dip ? high + dip * pow(part, 1.3) : high + dip;
    return vec3(way.xz * (cos(now) / max(length(way.xz), 1e-4)), sin(now)).xzy;
}

/** The air in a direction. */
vec3 air(vec3 way) {
    float up = max(way.y, 0.0);
    vec2 flatWay = way.xz / max(length(way.xz), 1e-4);
    vec2 flatSun = Sun.xz / max(length(Sun.xz), 1e-4);
    float turn = acos(clamp(dot(flatWay, flatSun), -1.0, 1.0)) / PI;
    float high = sqrt(asin(min(up, 1.0)) / (PI * 0.5));
    vec2 size = vec2(textureSize(Air, 0));
    return texture(Air, (vec2(turn, high) * (size - 1.0) + 0.5) / size).rgb;
}

/** How much gets through the air from out there. */
vec3 clear(float up) {
    float thick = 1.0 / (max(up, 0.0) + 0.05 * exp(-max(up, 0.0) * 14.0) + 0.012);
    return exp(-vec3(0.045, 0.075, 0.135) * thick);
}

// ---------------------------------------------------------------------------------------------- stars

vec2 face(vec3 d) {
    vec3 a = abs(d);
    return a.x > a.y && a.x > a.z ? vec2(d.z * sign(d.x), d.y) / a.x + vec2(3.1 * sign(d.x), 0.0)
            : a.y > a.z ? vec2(d.x, d.z * sign(d.y)) / a.y + vec2(0.0, 5.3 * sign(d.y)) : vec2(-d.x * sign(d.z), d.y) / a.z + vec2(1.7, 7.9 * sign(d.z));
}

vec3 stars(vec3 way) {
    vec3 d = vec3(dot(StarsX.xyz, way), dot(StarsY.xyz, way), dot(StarsZ.xyz, way));
    vec2 at = face(d);
    vec3 near = light(textureLod(Stars, at * 0.62, 0.0).rgb);
    vec3 far = light(textureLod(Stars, at.yx * 1.31 + 0.37, 0.0).rgb);
    // A band of far suns and glowing dust across the sky.
    float band = exp(-pow(dot(d, normalize(vec3(0.35, 0.25, 0.9))) / 0.33, 2.0));
    vec3 dust = light(texture(Nebula, d.xy * 0.42 + d.z * 0.23).rgb) * light(texture(Nebula, d.zy * 0.27 + 0.4).rgb);
    float twinkle = 0.75 + 0.25 * sin(Weather.w * 3.0 + dot(floor(at * 380.0), vec2(12.7, 71.3)));
    return near * 3.2 * twinkle + far * (0.6 + 2.2 * band) + (dust * 0.75 + vec3(0.0014, 0.0017, 0.0026)) * band;
}

// ---------------------------------------------------------------------------------------------- the planet

/** Its colour, and how much of what is behind it shows. */
vec4 giant(vec3 way) {
    const float SIZE = 0.115;
    vec3 out_ = Giant.xyz;
    vec3 side = normalize(cross(vec3(0.0, 0.0, 1.0), out_));
    vec3 over = cross(out_, side);
    vec2 at = vec2(dot(way, side), dot(way, over)) / SIZE;
    float r = length(at);
    if (dot(way, out_) < 0.0 || r > 1.25) {
        return vec4(0.0, 0.0, 0.0, 1.0);
    }
    float edge = fwidth(r) + 0.004;
    float disc = 1.0 - smoothstep(1.0 - edge, 1.0 + edge, r);
    vec3 normal = vec3(at, sqrt(max(0.0, 1.0 - min(r, 1.0) * min(r, 1.0))));
    vec3 lamp = vec3(sin(Giant.w), 0.12, cos(Giant.w));
    float lit = smoothstep(-0.12, 0.5, dot(normal, normalize(lamp)));
    // It is tilted, and its bands with it.
    vec2 lean = mat2(0.94, 0.34, -0.34, 0.94) * at;
    vec3 ground = light(texture(Planet, lean * 0.485 + 0.5).rgb);
    float bands = 0.80 + 0.20 * sin(lean.y * 21.0 + 2.5 * sin(lean.y * 7.0));
    ground *= mix(vec3(1.0), vec3(0.80, 0.92, 1.12), 0.6) * bands;
    float rim = pow(clamp(r, 0.0, 1.0), 6.0);
    vec3 colour = (ground * 1.7 * lit + vec3(0.10, 0.17, 0.30) * rim * lit) * disc;
    colour += vec3(0.05, 0.09, 0.17) * exp(-max(r - 1.0, 0.0) * 26.0) * (1.0 - disc) * max(0.0, dot(normalize(vec3(at, 0.25)), normalize(lamp)));
    return vec4(colour, 1.0 - disc);
}

// ---------------------------------------------------------------------------------------------- the ring

vec4 across(sampler2D picture, vec2 at, vec2 dx, vec2 dy) {
    return textureGrad(picture, at, dx, dy);
}

/** Its colour, and how much of what is behind it shows. */
vec4 ring(vec3 way) {
    vec3 up = RingUp.xyz;
    vec3 along = RingAlong.xyz;
    vec3 side = cross(along, up);
    float u = dot(way, up);
    float f = dot(way, along);
    float a = dot(way, side);
    float flat_ = u * u + f * f;
    // The line of sight meets the inside of a drum we stand in: at the bottom, and again over there.
    float t = 2.0 * u / max(flat_, 1e-6);
    float half_ = RingUp.w;
    float s = (t * a + RingAlong.w * half_) / half_;
    float soft = fwidth(s);
    float round_ = 2.0 * atan(u, abs(f)) * (f < 0.0 ? -1.0 : 1.0);
    // What is close by is the land we stand on, not something in the sky.
    float cover = u <= 0.0 ? 0.0 : (1.0 - smoothstep(1.0 - soft, 1.0 + soft, abs(s))) * smoothstep(0.03, 0.20, t);
    const float TILES = 22.0;
    vec2 at = vec2(round_ / (2.0 * PI) * TILES, s * 0.5 + 0.5);
    // Derivatives without the seam overhead, where one end meets the other.
    vec2 shifted = vec2(fract(at.x + 0.5), at.y);
    vec2 dx = abs(dFdx(at.x)) < abs(dFdx(shifted.x)) ? dFdx(at) : dFdx(shifted);
    vec2 dy = abs(dFdy(at.x)) < abs(dFdy(shifted.x)) ? dFdy(at) : dFdy(shifted);
    if (cover <= 0.0) {
        return vec4(0.0, 0.0, 0.0, 1.0);
    }
    float tile = floor(at.x);
    float turnd = mod(tile * 7.0, 3.0) < 1.0 ? 1.0 : 0.0;
    vec2 on = vec2(at.x + 0.31 * mod(tile * 5.0, 4.0), turnd > 0.5 ? 1.0 - at.y : at.y);
    // One stretch of land runs into the next.
    float seam = fract(at.x);
    vec3 here = light(across(Land, vec2(on.x * 0.84, 0.06 + on.y * 0.88), dx, dy).rgb);
    vec3 there = light(across(Land, vec2(at.x * 0.61 + 0.43, 0.94 - at.y * 0.88), dx, dy).rgb);
    vec3 ground = mix(there, here, smoothstep(0.0, 0.22, seam) * smoothstep(1.0, 0.78, seam));
    float tone = grey(ground);
    float sea = smoothstep(0.030, 0.010, tone);
    vec3 peaks = light(across(Peaks, at * vec2(9.0, 1.6), dx * 9.0, dy * 9.0).rgb);
    float green = smoothstep(0.25, 0.75, across(Cloud, at * vec2(0.7, 0.23) + 0.2, dx, dy).a);
    vec3 earth = mix(vec3(0.62, 0.50, 0.33), vec3(0.30, 0.46, 0.20), green);
    vec3 land = mix(ground * 2.6, earth * (0.30 + 3.8 * tone), 0.78) * (0.55 + 0.9 * grey(peaks));
    land = mix(land, vec3(0.012, 0.060, 0.150), sea);
    float cloudA = across(Cloud, at * vec2(1.9, 0.55) + vec2(Weather.w * 0.00008, 0.1), dx * 1.9, dy * 1.9).a;
    float cloudB = across(Wisps, at * vec2(0.73, 0.31), dx * 0.8, dy * 0.8).a;
    float cloud = smoothstep(0.62, 1.05, cloudA * 0.72 + cloudB * 0.6);
    land = mix(land, vec3(0.80), cloud * 0.9);
    // The wall that keeps the air in.
    float wall = smoothstep(0.945 - soft, 0.955 + soft, abs(s));
    vec3 metal = light(across(Wall, vec2(at.x * 3.0, s * 3.0), dx * 3.0, dy * 3.0).rgb) * 3.0 + 0.10;
    vec3 colour = mix(land, metal, wall);
    // Which way that ground faces: towards the middle.
    vec3 normal = normalize(up * (1.0 - t * u) - along * (t * f));
    float faces = dot(normal, Sun.xyz);
    float day = smoothstep(-0.05, 0.10, faces);
    float sunny = day * (0.16 + 0.84 * max(faces, 0.0));
    vec3 dusk = mix(vec3(1.0, 0.45, 0.20), vec3(1.0), smoothstep(0.0, 0.35, faces));
    vec3 shine = colour * dusk * (sunny + 0.13 * (1.0 - Sunlight.w)) * 2.1;
    // Water throws the sun back.
    vec3 back = reflect(way, normal);
    shine += vec3(1.0, 0.92, 0.8) * pow(max(dot(back, Sun.xyz), 0.0), 60.0) * sea * day * (1.0 - cloud) * 1.6;
    // Air over that ground, seen edge on.
    shine += vec3(0.05, 0.11, 0.24) * day * (0.35 + 0.65 * smoothstep(0.55, 0.96, abs(s))) * (1.0 - wall);
    // At night: a little light from the lit side, and what its builders left burning.
    vec3 lamps = light(across(Lights, vec2(at.x * 4.0, at.y * 2.0), dx * 4.0, dy * 4.0).rgb);
    vec3 night = colour * vec3(0.020, 0.026, 0.040) + vec3(0.35, 0.75, 1.0) * grey(lamps) * (0.12 + 0.5 * wall);
    shine += night * (1.0 - day);
    return vec4(shine * Overhead.w * cover, 1.0 - cover);
}

// ---------------------------------------------------------------------------------------------- clouds

float thick(vec2 at, float cover) {
    float shape = texture(Cloud, at).a;
    float body = texture(Cloud, at * 0.23 + 0.37).a;
    float lumps = texture(Puffs, at * 3.1).a;
    return smoothstep(1.0 - cover, 1.55 - cover, body * 0.85 + shape * 0.55 + (lumps - 0.5) * 0.35);
}

/** Lays the clouds over a colour. */
vec3 clouds(vec3 way, float towards, vec3 behind, vec3 overhead, vec3 horizon) {
    float up = way.y;
    if (up <= 0.004) {
        return behind;
    }
    float silver = 0.35 * pow(towards, 6.0) + 1.3 * pow(towards, 90.0);
    float rain = Weather.y;
    vec3 colour = behind;
    // High wisps of ice.
    vec2 high = (Eye.xz + way.xz / (up + 0.03) * 5200.0) / 15000.0 + Weather.w * vec2(0.00016, 0.00005);
    float ice = texture(Wisps, high).a * texture(Wisps, high * 0.31 + 0.21).a * 2.2;
    ice *= smoothstep(0.03, 0.30, up) * (1.0 - 0.7 * rain) * smoothstep(0.05, 0.4, Weather.x + 0.2);
    vec3 icy = Sunlight.rgb * (0.075 + 0.30 * silver) + overhead * 0.75;
    colour = mix(colour, icy, clamp(ice * 0.75, 0.0, 0.8));
    // A bank along the horizon, painted for Valhalla.
    float round_ = atan(way.x, way.z) / (2.0 * PI);
    float rise = asin(clamp(up, 0.0, 1.0)) / 0.21;
    vec4 bank = texture(Bank, vec2(round_ * 3.0 + Weather.w * 0.00001, 1.0 - clamp(rise, 0.0, 1.0)));
    float body = bank.a * smoothstep(1.0, 0.75, rise) * (0.55 + 0.45 * smoothstep(0.15, 0.6, Weather.x));
    vec3 paint = light(bank.rgb);
    float shape = clamp(grey(paint) * 4.2, 0.0, 1.4);
    vec3 far = horizon * (0.62 + 0.30 * shape) + Sunlight.rgb * (0.035 + 0.30 * silver) * shape;
    colour = mix(colour, far, body * smoothstep(0.0, 0.22, rise) * 0.85);
    // The near ones, broken by the wind.
    float height = 1100.0;
    vec2 at = (Eye.xz + way.xz / (up + 0.02) * height) / 5200.0 + Weather.w * vec2(0.00062, 0.00021);
    float cover = Weather.x;
    float body2 = thick(at, cover) * smoothstep(0.015, 0.11, up);
    if (body2 > 0.002) {
        vec2 lean = Sun.xz / max(Sun.y, 0.22) * 0.012;
        float shade = thick(at + lean, cover) * 0.6 + thick(at + lean * 2.6, cover) * 0.4;
        float lit = exp(-2.3 * shade) * (1.0 - 0.75 * rain) + 0.05;
        // Thick in the middle, thin and bright at the rims.
        float rim = 1.0 - smoothstep(0.0, 0.8, body2);
        vec3 near = Sunlight.rgb * (0.20 * lit + silver * (0.25 + 0.75 * rim) * 0.55)
                + mix(overhead, horizon, 0.55) * (0.95 - 0.30 * body2) * (1.0 - 0.45 * rain);
        // A closed lid still has its billows.
        float billow = texture(Cloud, at * 0.41 + 0.13).a * 0.6 + texture(Puffs, at * 1.7).a * 0.8;
        near *= mix(1.0, 0.42 + 0.95 * billow, rain);
        near += vec3(0.75, 0.82, 1.0) * Weather.z * (0.4 + 0.6 * shade);
        // Far off they fade into the air like everything else.
        near = mix(horizon, near, smoothstep(0.02, 0.24, up));
        colour = mix(colour, near, clamp(body2 * (0.86 + 0.14 * rain), 0.0, 1.0));
    }
    return colour;
}

#ifdef HALO_SPACE
// ---------------------------------------------------------------------------------------------- the ring from outside

// Here RingUp is where its middle is from us and how far its outside is from that, in its own blocks; RingAlong the way through it and how far it has
// turned; Overhead a way from its middle outwards and half its width. It is made of blocks, and close up so is the land on it.

const float THICK = 3.0, RIM = 2.0, FINE = 8.0;

float hash(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

float lumps(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x), mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
            mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x), mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float heaps(vec3 p) {
    return lumps(p) * 0.50 + lumps(p * 2.03 + 7.1) * 0.25 + lumps(p * 4.11 + 3.7) * 0.14 + lumps(p * 8.3 + 1.9) * 0.08 + lumps(p * 16.7) * 0.05;
}

/** Goes from block to block until it meets one of the ring's. @return how far that is, or below 0 */
float strike(vec3 o, vec3 d, out vec3 side) {
    float R = RingUp.w, W = Overhead.w;
    d += vec3(equal(d, vec3(0.0))) * 1e-6;
    side = vec3(0.0, 0.0, -sign(d.z));
    float t0 = (-W - o.z) / d.z, t1 = (W - o.z) / d.z;
    float t = max(min(t0, t1), 0.0), end = max(t0, t1);
    float a = dot(d.xy, d.xy), b = dot(o.xy, d.xy), c = dot(o.xy, o.xy);
    float outer = b * b - a * (c - R * R);
    if (outer <= 0.0) {
        return -1.0;
    }
    outer = sqrt(outer);
    bool round_ = (-b - outer) / a > t;
    t = max(t, (-b - outer) / a);
    end = min(end, (-b + outer) / a);
    float in_ = R - THICK - RIM - 1.0;
    float hole = b * b - a * (c - in_ * in_);
    float from = 1e9, to = 1e9;
    if (hole > 0.0) {
        from = (-b - sqrt(hole)) / a;
        to = (-b + sqrt(hole)) / a;
    }
    if (t > from && t < to) {
        t = to;
        round_ = true;
    }
    if (t >= end) {
        return -1.0;
    }
    vec2 on = sign(d.xy);
    vec2 cell = floor(o.xy + d.xy * (t + 1e-4));
    vec2 next = (cell + max(on, 0.0) - o.xy) / d.xy;
    vec2 each = abs(1.0 / d.xy);
    if (round_) {
        vec2 p = o.xy + d.xy * t;
        side = abs(p.x) > abs(p.y) ? vec3(-on.x, 0.0, 0.0) : vec3(0.0, -on.y, 0.0);
    }
    for (int i = 0; i < 220; i++) {
        float r = length(cell + 0.5);
        float leaves = min(min(next.x, next.y), end);
        if (r < R && r >= R - THICK) {
            return t;
        }
        if (r < R - THICK && r >= R - THICK - RIM) {
            // The wall along either edge.
            if (abs(o.z + d.z * t) >= W - 1.0) {
                return t;
            }
            float wall = (sign(d.z) * (W - 1.0) - o.z) / d.z;
            if (wall > t && wall < leaves) {
                side = vec3(0.0, 0.0, -sign(d.z));
                return wall;
            }
        }
        if (next.x < next.y) {
            t = next.x;
            next.x += each.x;
            cell.x += on.x;
            side = vec3(-on.x, 0.0, 0.0);
        } else {
            t = next.y;
            next.y += each.y;
            cell.y += on.y;
            side = vec3(0.0, -on.y, 0.0);
        }
        if (t > from && t < to) {
            t = to;
            cell = floor(o.xy + d.xy * (t + 1e-4));
            next = (cell + max(on, 0.0) - o.xy) / d.xy;
        }
        if (t >= end) {
            return -1.0;
        }
    }
    return -1.0;
}

/** In the ring's own axes, which turn with it: its blocks and the land on them are one thing. */
vec3 within(vec3 v) {
    vec3 x = Overhead.xyz * cos(RingAlong.w) + cross(RingAlong.xyz, Overhead.xyz) * sin(RingAlong.w);
    return vec3(dot(v, x), dot(v, cross(RingAlong.xyz, x)), dot(v, RingAlong.xyz));
}

/** What one sees of it in one direction; nothing at all where the last number is 0. @param fine how wide a pixel is, as an angle */
vec4 blocks(vec3 way, float fine) {
    vec3 o = within(-RingUp.xyz), d = within(way), sun = within(Sun.xyz), side;
    float t = strike(o, d, side);
    if (t < 0.0) {
        return vec4(0.0);
    }
    float R = RingUp.w, W = Overhead.w;
    vec3 p = o + d * t;
    float far = t * fine;
    vec3 in_ = vec3(-normalize(p.xy), 0.0);
    vec3 at = p - side * 0.01;
    vec3 small = (floor(at * FINE) + 0.5) / FINE;
    float grain = (hash(floor(at * FINE)) - 0.5) * clamp(1.4 - far * FINE, 0.0, 1.0);
    bool inside = dot(side, in_) > 0.2 && abs(p.z) < W - 1.0;
    vec3 colour, glow = vec3(0.0);
    vec3 normal;
    float shine = 0.0;
    if (inside) {
        normal = normalize(mix(side, in_, 0.72));
        float high = heaps(small * 0.085 + 11.0);
        float wet = lumps(small * 0.05 + 40.0) * 0.7 + lumps(small * 0.21 + 3.0) * 0.3;
        float sea = 0.475;
        if (high < sea) {
            colour = mix(vec3(0.004, 0.022, 0.075), vec3(0.02, 0.17, 0.22), smoothstep(sea - 0.07, sea, high));
            shine = 1.0;
        } else if (high < sea + 0.012) {
            colour = vec3(0.52, 0.45, 0.28);
        } else {
            vec3 green = mix(vec3(0.20, 0.25, 0.07), vec3(0.035, 0.11, 0.022), smoothstep(0.35, 0.62, wet));
            green = mix(vec3(0.42, 0.32, 0.17), green, smoothstep(0.26, 0.36, wet));
            colour = mix(green, vec3(0.20, 0.19, 0.18), smoothstep(0.585, 0.60, high));
            colour = mix(colour, vec3(0.80, 0.84, 0.90), step(0.645, high));
        }
        colour *= 1.0 + grain * 0.5;
        vec3 flock = (floor(at * FINE * 0.5) + 0.5) / FINE * 2.0;
        float cloud = heaps(flock * vec3(0.16, 0.16, 0.22) + vec3(Weather.w * 0.004, 0.0, 70.0));
        float lid = smoothstep(0.585, 0.63, cloud);
        colour = mix(colour, vec3(0.86), lid * 0.93);
        shine *= 1.0 - lid;
        // What its builders left burning.
        float lamps = step(0.988, hash(floor(at * FINE) + 9.0)) * step(0.56, lumps(small * 0.4 + 90.0)) * step(sea, high) * (1.0 - lid);
        glow = mix(vec3(1.0, 0.62, 0.25), vec3(0.3, 0.8, 1.0), step(0.5, hash(floor(at * 2.0)))) * lamps * 0.5;
    } else {
        normal = abs(side.z) > 0.5 ? side : normalize(mix(side, dot(side, in_) > 0.0 ? in_ : -in_, 0.45));
        vec2 on = abs(side.z) > 0.5 ? at.xy : vec2(abs(side.x) > 0.5 ? at.y : at.x, at.z);
        float plate = hash(vec3(floor(on / 3.0), 5.0)), panel = hash(vec3(floor(on * 2.0), 8.0));
        vec2 rest = abs(fract(on) - 0.5), rest2 = abs(fract(on * 2.0) - 0.5);
        float seams = max(smoothstep(0.44, 0.49, max(rest.x, rest.y)), 0.5 * smoothstep(0.42, 0.48, max(rest2.x, rest2.y))) * clamp(1.2 - far * 4.0, 0.0, 1.0);
        colour = vec3(0.17, 0.185, 0.21) * (0.55 + 0.55 * plate + 0.35 * panel) * (1.0 - 0.7 * seams) * (1.0 + grain * 0.25);
        float lamps = step(0.965, panel) * step(max(rest2.x, rest2.y), 0.16) + step(0.93, plate) * step(abs(fract(on.x * 2.0) - 0.5), 0.08) * 0.6;
        glow = vec3(0.16, 0.62, 1.0) * lamps * 0.9;
        shine = 0.10;
    }
    // Its own other side stands in the light.
    float lit = max(dot(normal, sun), 0.0);
    vec2 s2 = sun.xy;
    float out_ = -dot(p.xy, s2);
    if (out_ > 0.0 && dot(side, in_) > -0.5) {
        float z = p.z + sun.z * 2.0 * out_ / max(dot(s2, s2), 1e-4);
        lit *= smoothstep(W - 0.6, W + 0.6, abs(z));
    }
    vec3 warm = mix(vec3(1.0, 0.62, 0.38), vec3(1.0, 0.97, 0.92), smoothstep(0.0, 0.3, lit));
    vec3 light_ = warm * lit * 2.6 + vec3(0.010, 0.014, 0.024);
    vec3 seen = colour * light_ + glow * (1.0 - smoothstep(0.02, 0.25, lit));
    seen += warm * shine * pow(max(dot(reflect(d, normal), sun), 0.0), 40.0) * lit * 2.0;
    if (inside) {
        // The air it holds, thickest where one looks along it.
        float along = 1.0 - abs(dot(d, in_));
        seen += vec3(0.16, 0.40, 0.95) * (0.05 + 0.55 * along * along * along) * smoothstep(0.0, 0.3, lit);
    }
    return vec4(seen, 1.0);
}
#endif

void main() {
#ifdef HALO_ROUND
    // All ways on one square, up in its middle and down in its corners; beyond the rim it goes on where the fold leads.
    vec2 at = vWay.xy * 1.0625;
    if (abs(at.x) > 1.0) {
        at = vec2(sign(at.x) * 2.0 - at.x, -at.y);
    }
    if (abs(at.y) > 1.0) {
        at = vec2(-at.x, sign(at.y) * 2.0 - at.y);
    }
    vec3 way = vec3(at.x, 1.0 - abs(at.x) - abs(at.y), at.y);
    if (way.y < 0.0) {
        way.xz = (1.0 - abs(way.zx)) * vec2(way.x >= 0.0 ? 1.0 : -1.0, way.z >= 0.0 ? 1.0 : -1.0);
    }
    way = normalize(way);
#else
    vec3 way = normalize(vWay);
#endif
#ifdef HALO_SPACE
    vec3 dx = dFdx(way), dy = dFdy(way);
    float fine = max(length(dx), length(dy));
    vec4 ring_ = (blocks(normalize(way + dx * 0.125 + dy * 0.375), fine) + blocks(normalize(way - dx * 0.375 + dy * 0.125), fine)
            + blocks(normalize(way - dx * 0.125 - dy * 0.375), fine) + blocks(normalize(way + dx * 0.375 - dy * 0.125), fine)) * 0.25;
    vec3 side;
    float hidden = strike(within(-RingUp.xyz), within(Sun.xyz), side) < 0.0 ? 1.0 : 0.0;
    float off = acos(clamp(dot(way, Sun.xyz), -1.0, 1.0));
    vec3 glare = vec3(1.0, 0.96, 0.90) * (1.0 - smoothstep(0.0100, 0.0125, off)) * 80.0 * (1.0 - ring_.a);
    glare += vec3(1.0, 0.90, 0.78) * (0.9 * exp(-off * 42.0) + 0.16 * exp(-off * 9.0) + 0.025 * exp(-off * 2.2)) * hidden * Sun.w;
    // It lies over whatever sky there is: the ring hides it, the glare only adds to it.
    vec3 alone = pow(1.0 - exp(-glare * Eye.w), vec3(1.0 / 2.2));
    vec3 both = pow(1.0 - exp(-(ring_.rgb / max(ring_.a, 1e-4) + glare) * Eye.w), vec3(1.0 / 2.2));
    vec3 shown = both * ring_.a + alone * (1.0 - ring_.a);
    float cover = ring_.a + (1.0 - ring_.a) * max(alone.r, max(alone.g, alone.b));
    if (cover < 0.002) {
        discard;
    }
    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    fragColor = vec4(shown / cover + grain / 255.0, cover);
#else
    vec3 over = lifted(way);
#ifdef HALO_RING_OVERLAY
    vec4 planet = giant(way);
    vec4 band = ring(over);
    float cover = 1.0 - band.a * planet.a;
    // Fade gently into Complementary's horizon haze and overcast rain; daytime sky scatters in front of the ring.
    float vis = smoothstep(0.0, 0.20, over.y) * (1.0 - Weather.y * 0.92);
    float alpha = clamp(cover * vis * mix(0.62, 0.96, Sunlight.w), 0.0, 1.0);
    if (alpha < 0.002) {
        discard;
    }
    vec3 out_ = (planet.rgb * 0.55 * band.a + band.rgb) * clear(over.y);
    // Subtle daytime atmospheric veil keeps the sunlit ring feeling far behind the clouds rather than pasted on top.
    vec3 veil = air(over) * 0.55 * (1.0 - Sunlight.w);
    // At night the dark side of it is no darker than the air before it.
    veil += Dark.rgb * (0.6 + 0.9 * exp(-max(over.y, 0.0) * 5.0));
    vec3 shown = pow(1.0 - exp(-(out_ + veil) * Eye.w * 1.15), vec3(1.0 / 2.2));
    fragColor = vec4(shown, alpha);
#else
    vec3 up = air(over);
    vec3 overhead = air(vec3(0.0, 1.0, 0.0)) + Dark.rgb * 1.4;
    vec3 flatWay = normalize(vec3(way.x, 0.035, way.z));
    vec3 horizon = air(flatWay) + Dark.rgb * 2.2;
    vec3 left = clear(over.y);

    vec4 planet = giant(way);
    vec4 band = ring(over);
    vec3 out_ = stars(way) * Dark.w * planet.a;
    out_ += planet.rgb * 0.55;
    // The sun: a small fierce disc and the glare around it.
    float towards = dot(way, Sun.xyz);
    float off = acos(clamp(towards, -1.0, 1.0));
    vec3 disc = vec3(1.0, 0.93, 0.82) * (1.0 - smoothstep(0.0125, 0.0150, off)) * 60.0;
    disc += vec3(1.0, 0.86, 0.66) * (0.55 * exp(-off * 34.0) + 0.10 * exp(-off * 8.0)) * smoothstep(-0.10, 0.06, Sun.y);
    out_ += disc * Sun.w * (1.0 - 0.96 * Weather.y);
    out_ = out_ * band.a + band.rgb;

    // By day it stands out against the blue rather than drowning in it.
    float stands = (1.0 - band.a) * smoothstep(0.02, 0.22, over.y) * (1.0 - Sunlight.w);
    up *= 1.0 - 0.46 * stands;
    vec3 colour = out_ * left + up + Dark.rgb * (1.0 + 1.2 * exp(-max(over.y, 0.0) * 5.0));
    // Rain hangs a grey lid over it all.
    vec3 lid = vec3(grey(overhead + horizon) * 0.36) * vec3(0.92, 0.98, 1.06);
    colour = mix(colour, lid, Weather.y * 0.92);
    overhead = mix(overhead, lid, Weather.y * 0.92);
    horizon = mix(horizon, lid, Weather.y * 0.92);
    colour = clouds(over, max(towards, 0.0), colour, overhead, horizon);
    colour += vec3(0.5, 0.6, 0.8) * Weather.z * 0.25;

    vec3 shown = pow(1.0 - exp(-colour * Eye.w), vec3(1.0 / 2.2));
    // Down to where the land ends it is what the land fades into.
    shown = mix(shown, Haze.rgb, 1.0 - smoothstep(-0.004, Haze.w, over.y));
#ifdef HALO_ROUND
    float high = asin(clamp(way.y, -1.0, 1.0));
    vec4 land = texture(Around, vec2(atan(way.x, way.z) / (2.0 * PI) + 0.5, (high + PI * 0.5) / (PI * 0.5 + PI / 3.0)));
    // Far water and far land, where nothing near is in the way.
    shown = mix(shown, shown * vec3(0.55, 0.62, 0.66), smoothstep(0.0, -0.25, way.y));
    fragColor = vec4(mix(shown, land.rgb / max(land.a, 0.01), land.a * step(high, PI / 3.0)), 1.0);
#else
    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    fragColor = vec4(shown + grain / 255.0, 1.0);
#endif
#endif
#endif
}
