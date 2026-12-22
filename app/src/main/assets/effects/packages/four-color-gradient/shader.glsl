precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; vec3 g=mix(mix(vec3(0.95,0.25,0.12),vec3(0.2,0.45,1.0),uv.x),mix(vec3(1.0,0.75,0.2),vec3(0.55,0.2,0.9),uv.x),uv.y); uColor=mix(c.rgb,g,amount*0.55); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
