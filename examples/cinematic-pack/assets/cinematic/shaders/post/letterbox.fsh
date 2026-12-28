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
    float distanceToEdge = min(uv.y, 1.0 - uv.y);
    float mask = smoothstep(0.0, fwidth(uv.y), distanceToEdge - 0.125 * Amount);
    result = vec4(color.rgb * mask, color.a);
}
