#version 150

uniform sampler2D DepthSampler; // упакованная глубина
uniform mat4 InvViewProj;   // экран -> мир (относительно камеры)
uniform vec3 ConeOrigin;    // грудь игрока (относительно камеры)
uniform vec3 ConeDir;       // куда смотрит игрок
uniform float CosHalf;      // cos(половины угла конуса)
uniform float Range;        // длина конуса
uniform float Darkness;     // насколько темно вокруг

in vec2 texCoord;
out vec4 fragColor;

// «Перевёрнутая тень»: всё темнеет, кроме того, что попало в конус света.
void main() {
    // глубина упакована в RGB (см. depth_pack.fsh)
    vec3 rgb = floor(texture(DepthSampler, texCoord).rgb * 255.0 + 0.5);
    float depth = (rgb.r * 65536.0 + rgb.g * 256.0 + rgb.b) / 16777215.0;
    vec4 ndc = vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 w = InvViewProj * ndc;
    vec3 p = w.xyz / w.w;              // точка мира в этом пикселе

    vec3 v = p - ConeOrigin;
    float d = length(v);
    float c = dot(v / max(d, 1e-4), ConeDir);

    float inAngle = smoothstep(CosHalf - 0.035, CosHalf + 0.010, c); // мягкий край по углу
    float inRange = 1.0 - smoothstep(Range - 0.5, Range, d);         // мягкий край по длине
    float light = inAngle * inRange;
    if (depth >= 0.99999) light = 0.0;                                    // небо — всегда в тени

    fragColor = vec4(0.0, 0.0, 0.0, Darkness * (1.0 - light));
}
