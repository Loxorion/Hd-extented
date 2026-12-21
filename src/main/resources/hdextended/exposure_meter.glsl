#include HD_VERSION
uniform sampler2D sceneColor;
uniform sampler2D priorExposure;
uniform float seconds;
out float Exposure;
void main() {
    // Geometric mean of a center-weighted grid in the coarse luminance pyramid.
    float sum=0.0,weight=0.0;
    const vec3 luma=vec3(.2126,.7152,.0722);
    for(int y=0;y<5;y++) for(int x=0;x<5;x++) {
        vec2 uv=(vec2(x,y)+.5)/5.0;
        float w=1.0+2.0*(1.0-length(uv-.5));
        vec3 c=textureLod(sceneColor,uv,5.0).rgb;
        sum+=log(max(.015,dot(c*c,luma)))*w;
        weight+=w;
    }
    float average=exp(sum/weight);
    // Preserve night brightness and avoid sudden changes when the camera turns.
    float desired=clamp(pow(.19/max(average,.01),.30),.74,1.34);
    float previous=texelFetch(priorExposure,ivec2(0),0).r;
    float rate=desired<previous?2.2:1.05;
    Exposure=mix(previous,desired,1.0-exp(-seconds*rate));
}
