precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float y=dot(c.rgb,vec3(0.2126,0.7152,0.0722)); float glow=smoothstep(0.45,0.95,y); uColor=c.rgb+vec3(1.0,0.72,0.35)*glow*amount*0.45; gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
