precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; float y=dot(c.rgb,vec3(0.2126,0.7152,0.0722)); vec3 a=vec3(0.08,0.12,0.38); vec3 b=vec3(0.0,0.85,0.68); vec3 d=vec3(1.0,0.75,0.24); outColor=mix(mix(a,b,smoothstep(0.0,0.55,y)),d,smoothstep(0.48,1.0,y)); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
