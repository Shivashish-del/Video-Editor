precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float y=dot(c.rgb,vec3(0.299,0.587,0.114)); vec3 q=c.rgb-y; float a=amount*2.2; uColor=clamp(vec3(y)+q*mat3(cos(a),sin(a),0.0,-sin(a),cos(a),0.0,0.0,0.0,1.0),0.0,1.0); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
