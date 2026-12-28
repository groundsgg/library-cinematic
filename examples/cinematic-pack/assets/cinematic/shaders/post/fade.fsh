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
    result = vec4(color.rgb * (1.0 - Amount), color.a);
}
