precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; float n=0.5+0.25*sin(uv.x*18.0+sin(uv.y*13.0))+0.25*cos(uv.y*21.0+sin(uv.x*10.0)); outColor=mix(c.rgb,vec3(n*0.6,n*0.8,n),amount*0.6); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
