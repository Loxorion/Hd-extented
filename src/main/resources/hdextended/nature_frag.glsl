#include HD_VERSION
in vec3 vNormal;
in vec3 vColor;
in float vDistance;
uniform vec3 sun;
uniform vec3 horizon;
uniform float maxDistance;
out vec4 FragColor;
void main() {
    vec3 n=normalize(vNormal);
    float diffuse=abs(dot(n,normalize(sun+vec3(0,-.0001,0))));
    float skyStrength=smoothstep(.015,.32,dot(horizon,vec3(.2126,.7152,.0722)));
    float light=mix(.31,.76,skyStrength)+.24*diffuse*skyStrength;
    vec3 result=vColor*light;
    float fade=1.0-smoothstep(maxDistance*.78,maxDistance,vDistance);
    if(fade<=0.001) discard;
    FragColor=vec4(clamp(result,0.0,1.0),fade);
}
