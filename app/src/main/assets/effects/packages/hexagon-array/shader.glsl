precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 p=fract(uv*vec2(14.0,24.0)); float e=max(abs(p.x-0.5),abs(p.y-0.5)*0.85); outColor=mix(c.rgb,vec3(0.1,0.8,0.75),step(0.42,e)*amount*0.6); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
