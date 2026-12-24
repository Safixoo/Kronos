#version 330

in vec4 v_VertInfo;

uniform float u_Distance;
uniform vec4 u_Color;

void main() {
    float factor = 1.0 - smoothstep(u_Distance * 0.65, u_Distance, v_VertInfo.w);
    gl_FragColor = vec4(v_VertInfo.rgb, factor) * u_Color;
}
