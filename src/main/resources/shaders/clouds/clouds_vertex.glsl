#version 330

out vec4 v_VertInfo;

uniform ivec2 u_PlayerCell;
uniform vec3 u_CloudOffset;
uniform mat4 u_Mvp;

uniform usamplerBuffer u_CloudBuffer;
uniform vec4 u_Vertices[24];

vec3 getVertexPosition(uvec4 vertexData) {
    vertexData &= 0xFFu;
    return vec3(vertexData.xwy) + u_Vertices[int(vertexData.z) + (gl_VertexID & 3)].xyz;
}

void main() {
    uvec4 vertexData = texelFetch(u_CloudBuffer, gl_VertexID >> 2);
    vec3 cloudPosition = getVertexPosition(vertexData) + u_CloudOffset;
    gl_Position = u_Mvp * vec4(cloudPosition, 1.0);

    v_VertInfo = vec4(vertexData.rgb >> 8u, length(cloudPosition));
}
