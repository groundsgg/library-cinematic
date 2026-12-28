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
    vec2 pixel = 1.0 / vec2(textureSize(InSampler, 0));
    vec3 glow = vec3(0.0);
    for (int i = -2; i <= 2; ++i) {
        for (int j = -2; j <= 2; ++j) {
            vec2 tap = vec2(i, j);
            vec3 light = texture(InSampler, clamp(uv + tap * pixel * 2.0, pixel, 1.0 - pixel)).rgb;
            float luminance = dot(light, vec3(0.2126, 0.7152, 0.0722));
            glow += light * smoothstep(0.72, 0.98, luminance) * exp(-0.45 * dot(tap, tap));
        }
    }
    result = vec4(color.rgb + (1.0 - color.rgb) * glow * (0.12 * Amount), color.a);
}
