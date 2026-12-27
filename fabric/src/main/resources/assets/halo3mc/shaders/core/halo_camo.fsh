#version 330
#extension GL_ARB_separate_shader_objects : require

// What is behind somebody under active camouflage, moved aside by the way his surface leans: active_camo.fx of Halo 3.

layout(std140) uniform HaloOwn {
    vec4 Hidden;    // first bone texel, how far
};

uniform sampler2D Picture;

layout(location = 0) in vec3 vBend;
layout(location = 0) out vec4 fragColor;

float noise(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

void main() {
    // The rest of him is drawn where this is not.
    if (Hidden.y < 0.999 && noise(gl_FragCoord.xy) < 1.0 - Hidden.y) {
        discard;
    }
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(Picture, 0));
    uv -= vBend.xy * 0.25 * vec2(1.0 / 16.0, 1.0 / 9.0) / max(0.5, vBend.z / 3.048);
    fragColor = vec4(texture(Picture, uv).rgb, 0.25);
}
