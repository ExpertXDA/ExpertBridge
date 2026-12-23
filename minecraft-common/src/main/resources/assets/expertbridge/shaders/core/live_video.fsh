#version 150

uniform sampler2D Planes;
out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    int lumaHeight = textureSize(Planes, 0).y * 2 / 3;
    ivec2 chroma = ivec2((pixel.x / 2) * 2, lumaHeight + pixel.y / 2);
    float y = (texelFetch(Planes, pixel, 0).r - 16.0 / 255.0) * (255.0 / 219.0);
    float u = texelFetch(Planes, chroma, 0).r - 128.0 / 255.0;
    float v = texelFetch(Planes, chroma + ivec2(1, 0), 0).r - 128.0 / 255.0;
    fragColor = vec4(y + 1.5960 * v, y - 0.3918 * u - 0.8130 * v, y + 2.0172 * u, 1.0);
}
