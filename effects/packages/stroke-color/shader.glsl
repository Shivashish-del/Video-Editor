precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; vec2 t=uTexelStep; float e=length(sampleAt(uv+vec2(t.x,0.0)).rgb-sampleAt(uv-vec2(t.x,0.0)).rgb)+length(sampleAt(uv+vec2(0.0,t.y)).rgb-sampleAt(uv-vec2(0.0,t.y)).rgb); uColor=mix(c.rgb,vec3(0.15,0.9,0.8),smoothstep(0.08,0.32,e)*amount); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
