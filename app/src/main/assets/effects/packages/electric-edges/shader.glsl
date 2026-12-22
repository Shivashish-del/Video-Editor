precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; vec2 t=uTexelStep*2.0; float e=length(sampleAt(uv+t).rgb-sampleAt(uv-t).rgb); uColor=mix(c.rgb,vec3(0.05,0.85,1.0)*e*3.0,clamp(amount,0.0,1.0)); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
