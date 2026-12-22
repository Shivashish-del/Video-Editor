precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float r=length(uv-vec2(0.72,0.3)); float f=exp(-r*24.0)+exp(-abs(uv.y-0.3)*80.0)*0.16; uColor=c.rgb+vec3(1.0,0.78,0.45)*f*amount; gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
