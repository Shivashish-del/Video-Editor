precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec2 d=uv-vec2(0.5); float r=length(d); uv=vec2(0.5)+d*(1.0-amount*0.45*(1.0-smoothstep(0.0,0.72,r))); vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
