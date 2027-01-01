#version 330
#extension GL_ARB_separate_shader_objects : require

// The land beyond the chunks: what the blocks there would look like from so far away, in the light halo_day.fsh gives those that are near.

layout(location = 0) in vec3 vFrom;
layout(location = 1) in vec4 vGround;
layout(location = 2) in vec4 vTrees;
layout(location = 3) in vec4 vNormal;

layout(std140) uniform HaloVista {
    vec4 Eye;     // where the camera is, within a square of 4096 blocks; w: how wide a pixel is, as an angle
    vec4 Haze;    // what the land fades into, as shown; how much of all this there is
    vec4 Mist;    // where that begins and ends; how high the sea is; whether it is night
    vec4 Sun;     // towards it; how much of Halo's light there is
    vec4 Hour;    // what the open air gets of Minecraft's light just now; ticks
    vec4 Chunks;  // where the camera is from the corner of its chunk, x and z; which chunk of the picture that is; how far all goes
};

uniform sampler2D There;

layout(location = 0) out vec4 fragColor;

// The pattern starts over where the camera's square does.
float spot(vec2 at, float size) {
    vec2 p = mod(floor(at / size), 4096.0 / size);
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float soft(vec2 at, float size) {
    vec2 f = fract(at / size);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(spot(at, size), spot(at + vec2(size, 0.0), size), f.x), mix(spot(at + vec2(0.0, size), size), spot(at + vec2(size), size), f.x), f.y);
}

void main() {
    float far = length(vFrom.xz);
    vec2 chunk = floor((vFrom.xz + Chunks.xy) / 16.0) + Chunks.z;
    if (far > Chunks.w || all(greaterThanEqual(chunk, vec2(0.0))) && all(lessThan(chunk, vec2(textureSize(There, 0)))) && texelFetch(There, ivec2(chunk), 0).r > 0.5) {
        discard;
    }
    vec3 to = normalize(vFrom);
    vec2 at = vFrom.xz + Eye.xz;
    // How much land a pixel holds: what is smaller is only its mean.
    float holds = length(vFrom) * Eye.w / max(-to.y, 0.08);
    float fine = clamp(1.6 - holds / 4.0, 0.0, 1.0), middling = clamp(1.6 - holds / 16.0, 0.0, 1.0), coarse = clamp(1.6 - holds / 64.0, 0.0, 1.0);
    vec3 n = normalize(vNormal.xyz);
    float wet = smoothstep(0.45, 0.55, vTrees.a);

    // Woods are crowns with gaps, and a few trees stand in clumps.
    float clump = mix(0.5, soft(at, 24.0), coarse) * 0.65 + mix(0.5, soft(at, 7.0), middling) * 0.35;
    float many = mix(vGround.a, smoothstep(-0.10, 0.10, vGround.a * 0.86 - clump + 0.06), coarse);
    float crowns = mix(1.0, 0.70 + 0.60 * spot(at, 4.0), fine) * mix(1.0, 0.80 + 0.40 * soft(at, 12.0), middling);
    vec3 ground = vGround.rgb * mix(1.0, 0.90 + 0.20 * spot(at, 2.0), fine) * mix(1.0, 0.90 + 0.20 * soft(at, 32.0), coarse);
    // A slope of blocks shows their sides: earth under the grass.
    float slope = length(n.xz) / max(n.y, 0.05), sides = slope / (slope + 1.3);
    vec3 earth = mix(vec3(0.36, 0.26, 0.19), vGround.rgb * 0.72, clamp(vGround.r - vGround.g + 0.5 + vNormal.w, 0.0, 1.0));
    ground = mix(ground, earth, mix(sides, smoothstep(0.02, -0.02, fract(vFrom.y + Eye.y) - sides), fine) * 0.8);
    // Nothing grows where it is steep, and no snow stays there.
    float steep = smoothstep(0.80, 0.62, n.y);
    vec3 rock = vec3(0.47, 0.47, 0.48) * (0.85 + 0.30 * mix(0.5, soft(vec2(at.x + at.y, vFrom.y * 3.0), 16.0), coarse));
    ground = mix(ground, rock, steep * 0.85);
    vec3 albedo = mix(ground, vTrees.rgb * crowns, many * (1.0 - steep * 0.7));
    n = normalize(mix(n, normalize(n + vec3(spot(at, 4.0) - 0.5, 0.0, spot(at + 91.0, 4.0) - 0.5) * 1.1), many * fine * 0.8));

    // The same light as on what is near.
    bool night = Mist.w > 0.5;
    float low = 1.0 - clamp((Sun.y - 0.08) / 0.42, 0.0, 1.0);
    vec3 sun = night ? vec3(0.42, 0.52, 0.80) : mix(vec3(1.40, 1.13, 0.73), vec3(2.20, 1.20, 0.50), low);
    vec3 sky = night ? vec3(0.60, 0.67, 0.84) : mix(vec3(0.36, 0.42, 0.53), vec3(0.56, 0.50, 0.54), low);
    float shade = 1.0 - 0.45 * many; // trees stand in each other's shadow
    vec3 light = sky * (0.88 + 0.12 * n.y) + sun * max(dot(n, Sun.xyz), 0.0) * shade;
    vec3 c = pow(albedo * Hour.rgb, vec3(2.2)) * mix(vec3(0.94), light, Sun.w);

    // Water: its own colour from above, the sky at a glance, and the sun's track on it.
    if (wet > 0.0) {
        vec3 wave = normalize(vec3((soft(at + Hour.w * 0.04, 9.0) - 0.5) * 0.10 * middling, 1.0, (soft(at.yx - Hour.w * 0.03, 9.0) - 0.5) * 0.10 * middling));
        float glance = 0.03 + 0.97 * pow(1.0 - clamp(dot(-to, wave), 0.0, 1.0), 5.0);
        vec3 deep = pow(vGround.rgb * Hour.rgb, vec3(2.2)) * mix(vec3(1.0), sky + sun * max(Sun.y, 0.0) * 0.5, Sun.w);
        vec3 mirrored = pow(Haze.rgb, vec3(2.2)) * vec3(0.78, 0.88, 1.0);
        float track = pow(max(dot(reflect(to, wave), Sun.xyz), 0.0), 220.0);
        c = mix(c, mix(deep, mirrored, glance) + sun * track * 1.4 * Sun.w * (night ? 0.3 : 1.0), wet);
    }
    vec3 over = max(c - 0.6, vec3(0.0));
    c = min(c, vec3(0.6)) + over / (1.0 + over * 1.4);
    float mist = clamp((length(vFrom) - Mist.x) / max(Mist.y - Mist.x, 1.0), 0.0, 1.0);
    // The last of it is all air.
    mist = max(mist, smoothstep(Chunks.w * 0.72, Chunks.w * 0.98, far));
    fragColor = vec4(mix(pow(c, vec3(1.0 / 2.2)), Haze.rgb, mist), 1.0);
}
