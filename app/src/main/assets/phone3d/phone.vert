#version 300 es
// The phone model's vertex shader. uModel places a part in the studio; uLocal places it in the
// phone, in millimetres, which is what the lighting effects measure in.
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;

uniform mat4 uViewProj;
uniform mat4 uModel;
uniform mat4 uLocal;

out vec3 vWorld;
out vec3 vNormal;
out vec2 vUv;
out vec3 vBody;

void main() {
    vec4 world = uModel * vec4(aPosition, 1.0);
    vWorld = world.xyz;
    // The model is only ever turned and scaled evenly, so its own matrix carries the normals.
    vNormal = mat3(uModel) * aNormal;
    vUv = aUv;
    vBody = (uLocal * vec4(aPosition, 1.0)).xyz;
    gl_Position = uViewProj * world;
}
