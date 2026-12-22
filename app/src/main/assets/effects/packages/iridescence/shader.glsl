precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float p=(uv.x+uv.y)*8.0+dot(c.rgb,vec3(0.333))*5.0; vec3 ir=0.5+0.5*cos(p+vec3(0.0,2.1,4.2)); uColor=mix(c.rgb,ir,amount*0.5); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
