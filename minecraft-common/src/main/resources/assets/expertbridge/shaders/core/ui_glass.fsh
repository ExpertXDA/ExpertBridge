#version 330

uniform sampler2D Sampler0;
in vec2 texCoord0;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    vec2 sampleSize = vec2(textureSize(Sampler0, 0));
    vec2 pixel = 1.0 / sampleSize;
    vec2 uv = texCoord0;
    vec2 border = min(uv, 1.0 - uv) * sampleSize;
    float edge = 1.0 - smoothstep(0.0, 30.0, min(border.x, border.y));
    vec2 direction = normalize(vec2(0.0001) + uv - 0.5);
    vec2 displacement = direction * pixel * (vertexColor.r * 4.0) * (0.25 + 0.75 * edge);
    fragColor = vec4(texture(Sampler0, clamp(uv + displacement, vec2(0.0), vec2(1.0))).rgb, 1.0);
}
