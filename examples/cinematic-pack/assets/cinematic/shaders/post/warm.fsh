#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 result;

void main() {
    vec4 color = texture(InSampler, uv);
    vec3 grade = color.rgb * vec3(1.07, 0.98, 0.82) + vec3(0.025, 0.01, 0.015);
    result = vec4(min(grade, vec3(1.0)), color.a);
}
