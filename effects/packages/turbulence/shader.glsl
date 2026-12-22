precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec2 p=uv; p+=amount*0.018*vec2(sin(uv.y*36.0)+cos(uv.x*25.0),sin(uv.x*31.0)+cos(uv.y*22.0)); uv=p; vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
