#version 330
#extension GL_ARB_separate_shader_objects : require

// Halo's last touch on a picture: the glow of what is bright, its colours turned and filtered, its curve.

layout(std140) uniform HaloGrade {
    vec4 Red;
    vec4 Green;
    vec4 Blue;
    vec4 Curve;     // times the light, power of the brightness, how much of the glow, 1 for the glow's source
    vec4 Glow;      // where glowing starts, what glows of everything
};

uniform sampler2D Picture;
uniform sampler2D Glowing;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

float grain(vec2 at) {
    return fract(52.9829189 * fract(dot(at, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec3 c = pow(texture(Picture, texCoord).rgb, vec3(2.2));
    if (Curve.w > 0.5) {
        float most = max(max(c.r, c.g), c.b);
        fragColor = vec4(c * (max(most * Glow.y, most - Glow.x) / max(most, 1e-4)), 1.0);
        return;
    }
    c += texture(Glowing, texCoord).rgb * (0.25 * Curve.z);
    // More light than the picture can show runs into white softly.
    c = Curve.x > 1.0 ? 1.0 - pow(max(1.0 - c, vec3(0.0)), vec3(Curve.x)) : c * Curve.x;
    vec4 one = vec4(c, 1.0);
    c = max(vec3(dot(Red, one), dot(Green, one), dot(Blue, one)), vec3(0.0));
    float bright = dot(c, vec3(0.3333));
    c *= bright > 1e-5 ? pow(bright, Curve.y) / bright : 1.0;
    c = pow(min(c, vec3(1.0)), vec3(1.0 / 2.2));
    fragColor = vec4(c + (grain(gl_FragCoord.xy) - 0.5) / 255.0, 1.0);
}
