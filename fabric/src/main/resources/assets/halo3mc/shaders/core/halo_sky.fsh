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

void main() {
    vec3 way = normalize(vWay);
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
    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    fragColor = vec4(shown + grain / 255.0, 1.0);
#endif
}
