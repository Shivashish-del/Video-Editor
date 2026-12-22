precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 p=(uv-vec2(0.5))*3.0; float h=pow(p.x*p.x+p.y*p.y-1.0,3.0)-p.x*p.x*p.y*p.y*p.y; outColor=mix(c.rgb,vec3(1.0,0.15,0.35),step(h,0.0)*amount); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
