#version 150

in vec3 Position;
out vec2 texCoord;

// полноэкранный прямоугольник: вершины уже в координатах экрана (-1..1)
void main() {
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    texCoord = Position.xy * 0.5 + 0.5;
}
