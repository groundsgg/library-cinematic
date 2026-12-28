#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D StateSampler;
layout(location = 0) out vec4 result;

void main() {
    result = texelFetch(StateSampler, ivec2(0), 0);
}
