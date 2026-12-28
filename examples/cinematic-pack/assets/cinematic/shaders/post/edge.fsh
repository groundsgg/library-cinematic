#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 result;

layout(std140) uniform Strength {
    float Amount;
};

void main() {
    vec4 color = texture(InSampler, uv);
    vec2 offset = uv * 2.0 - 1.0;
    float falloff = smoothstep(0.18, 1.85, dot(offset, offset));
    result = vec4(color.rgb * (1.0 - 0.53 * falloff * Amount), color.a);
}
