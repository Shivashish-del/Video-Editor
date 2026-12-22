precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; uColor=pow(max(c.rgb*exp2(amount*2.0),vec3(0.0)),vec3(1.0/(1.0+max(amount,0.0)*0.6))); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
