precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 t=uTexelStep; vec3 gx=sampleAt(uv+vec2(t.x,0.0)).rgb-sampleAt(uv-vec2(t.x,0.0)).rgb; vec3 gy=sampleAt(uv+vec2(0.0,t.y)).rgb-sampleAt(uv-vec2(0.0,t.y)).rgb; outColor=vec3(length(gx)+length(gy))*amount; gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
