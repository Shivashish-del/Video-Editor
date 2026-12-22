precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float edge=min(min(uv.x,1.0-uv.x),min(uv.y,1.0-uv.y)); float glow=1.0-smoothstep(0.0,0.12,edge); uColor=c.rgb+vec3(0.3,0.75,1.0)*glow*amount*0.6; gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
