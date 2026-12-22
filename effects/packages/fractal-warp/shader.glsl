precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec2 p=uv-vec2(0.5); p+=amount*0.025*vec2(sin(p.y*28.0+sin(p.x*17.0)),cos(p.x*26.0+sin(p.y*15.0))); uv=vec2(0.5)+p; vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
