#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Behind;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vec4(texelFetch(Behind, ivec2(gl_FragCoord.xy), 0).rgb, 1.0);
}
