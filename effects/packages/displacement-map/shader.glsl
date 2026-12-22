precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); float n=sin(uv.y*31.0+sin(uv.x*17.0))*cos(uv.x*23.0); uv+=vec2(n,-n)*amount*0.035; vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
