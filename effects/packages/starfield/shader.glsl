precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 q=floor(uv*vec2(95.0,160.0)); float n=step(0.993,fract(sin(dot(q,vec2(17.1,91.7)))*43758.5453)); float tw=0.5+0.5*sin(uTime*2.0+q.x); outColor+=vec3(0.6,0.8,1.0)*n*tw*amount; gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
