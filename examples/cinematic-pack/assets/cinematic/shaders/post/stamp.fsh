#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D StateSampler;
layout(location = 0) out vec4 result;

void main() {
    result = texelFetch(StateSampler, ivec2(0), 0);
    if (result.a == 0.0) {
        uint start = uint(fract(GameTime) * 16777216.0);
        result = vec4(vec3(start >> 16u, (start >> 8u) & 255u, start & 255u) / 255.0, 1.0);
    }
}
