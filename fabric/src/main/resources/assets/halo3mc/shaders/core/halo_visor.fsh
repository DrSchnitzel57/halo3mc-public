#version 330
#extension GL_ARB_separate_shader_objects : require

// Lays the visor over the picture the way light does.

layout(std140) uniform HudTint {
    vec4 Tint;
};

uniform sampler2D Behind;
uniform sampler2D Visor;

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    vec4 visor = texelFetch(Visor, at, 0);
    vec4 seen = texelFetch(Behind, at, 0);
    if (visor.a + Tint.a < 0.0005) {
        fragColor = seen;
        return;
    }
    vec3 light = mix(pow(seen.rgb, vec3(2.2)), pow(Tint.rgb, vec3(2.2)), Tint.a);
    // Skies are brighter here than any of Halo's: the visor brightens against them, as its wearer would have it.
    visor.rgb *= 1.0 + 1.3 * smoothstep(0.12, 0.6, dot(light, vec3(0.2126, 0.7152, 0.0722)));
    fragColor = vec4(pow(light * (1.0 - visor.a) + visor.rgb, vec3(1.0 / 2.2)), 1.0);
}
