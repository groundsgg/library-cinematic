#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

#include <cinematic:showcase.glsl>

uniform sampler2D StateSampler;
uniform sampler2D InSampler;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 result;

void main() {
    vec3 stamp = round(texelFetch(StateSampler, ivec2(0), 0).rgb * 255.0);
    float start = dot(stamp, vec3(65536.0, 256.0, 1.0)) / 16777216.0;
    float t = mod((GameTime - start) * 1200.0 + 600.0, 1200.0) - 600.0;
    float reveal = 1.0 - cinematic_fade(t);
    float edge = cinematic_vignette(t);
    float bloom = cinematic_bloom(t);
    vec4 color = texture(InSampler, uv);
    if (bloom > 0.0) {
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
        color.rgb += (1.0 - color.rgb) * glow * (0.12 * bloom);
    }
    vec2 offset = uv * 2.0 - 1.0;
    float falloff = smoothstep(0.18, 1.85, dot(offset, offset));
    float border = min(uv.y, 1.0 - uv.y) - 0.125 * cinematic_letterbox(t);
    float coverage = clamp(0.5 + border / fwidth(uv.y), 0.0, 1.0);
    result = vec4(color.rgb * (1.0 - 0.53 * falloff * edge) * reveal * coverage, color.a);
}
