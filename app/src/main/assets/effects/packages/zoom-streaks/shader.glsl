precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; vec2 d=(uv-vec2(0.5))*amount*0.045; vec3 s=(sampleAt(uv-d).rgb+sampleAt(uv-d*0.66).rgb+sampleAt(uv-d*0.33).rgb+c.rgb)*0.25; uColor=mix(c.rgb,s,amount); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
