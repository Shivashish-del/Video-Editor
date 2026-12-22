precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); float a=sin(uv.y*42.0+sin(uv.x*19.0)); float b=cos(uv.x*39.0+cos(uv.y*21.0)); uv+=amount*0.026*vec2(a,b); vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
