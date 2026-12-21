#include HD_VERSION
layout(location=0) in vec3 position;
layout(location=1) in vec3 normal;
layout(location=2) in vec3 color;
layout(location=3) in float wind;
uniform mat4 projection;
uniform vec3 camera;
uniform vec2 origin;
uniform float time;
uniform float maxDistance;
out vec3 vNormal;
out vec3 vColor;
out float vDistance;
void main() {
    vec3 p=position;
    float phase=dot(p.xz+origin,vec2(.016,.011))+time*1.7;
    p.xz+=vec2(sin(phase),cos(phase*.83))*wind*2.8;
    vNormal=normal;
    vColor=color;
    vDistance=length(p.xz-camera.xz);
    gl_Position=projection*vec4(p,1.0);

}
