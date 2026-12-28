#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 result;

void main() {
    vec4 color = texture(InSampler, uv);
    float gray = dot(color.rgb, vec3(0.2126, 0.7152, 0.0722));
    result = vec4(vec3(clamp(gray * 1.15 - 0.06, 0.0, 1.0)), color.a);
}
