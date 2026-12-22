precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); float n=sin(uv.x*150.0)*cos(uv.y*130.0); float edge=min(min(uv.x,1.0-uv.x),min(uv.y,1.0-uv.y)); float cut=step(amount*0.025*n+0.012,edge); vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a*cut); return; vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
