precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; vec3 b=(sampleAt(uv+uTexelStep*2.0).rgb+sampleAt(uv-uTexelStep*2.0).rgb+sampleAt(uv+uTexelStep*vec2(2.0,-2.0)).rgb+sampleAt(uv+uTexelStep*vec2(-2.0,2.0)).rgb)*0.25; uColor=mix(c.rgb,c.rgb+b*0.65,amount); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
