precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec2 d=uv-vec2(0.5); float a=atan(d.y,d.x); float r=length(d); r+=sin(a*12.0)*amount*0.035; uv=vec2(0.5)+vec2(cos(a),sin(a))*r; vec4 c=texture2D(uTexSampler,clamp(uv,vec2(0.001),vec2(0.999))); gl_FragColor=vec4(c.rgb,c.a); }
