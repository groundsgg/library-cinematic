#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D StateSampler;
uniform sampler2D InSampler;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 result;

layout(std140) uniform Transition {
    vec2 Limits;
    float Bars;
    float Duration;
};

void main() {
    vec3 stamp = round(texelFetch(StateSampler, ivec2(0), 0).rgb * 255.0);
    float start = dot(stamp, vec3(65536.0, 256.0, 1.0)) / 16777216.0;
    float t = mod((GameTime - start) * 1200.0 + 600.0, 1200.0) - 600.0;
    float amount = mix(Limits.x, Limits.y, smoothstep(0.0, Duration, t));
    float border = min(uv.y, 1.0 - uv.y) - 0.125 * amount;
    float coverage = clamp(0.5 + border / fwidth(uv.y), 0.0, 1.0);
    vec4 color = texture(InSampler, uv);
    result = vec4(color.rgb * mix(1.0 - amount, coverage, Bars), color.a);
}
