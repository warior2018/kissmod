#version 150

uniform sampler2D DepthSampler; // глубина основного кадра
in vec2 texCoord;
out vec4 fragColor;

// Упаковываем глубину (0..1) в 24 бита обычной цветной текстуры RGB.
void main() {
    float d = clamp(texture(DepthSampler, texCoord).r, 0.0, 1.0);
    float v = floor(d * 16777215.0 + 0.5);
    float r = floor(v / 65536.0);
    float g = floor((v - r * 65536.0) / 256.0);
    float b = v - r * 65536.0 - g * 256.0;
    fragColor = vec4(r / 255.0, g / 255.0, b / 255.0, 1.0);
}
