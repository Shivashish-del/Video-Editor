precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 p=uv-vec2(0.5); float r=length(p); float a=atan(p.y,p.x); float n=6.0; a=mod(a+3.14159/n,6.28318/n)-3.14159/n; uv=vec2(0.5)+r*vec2(cos(a),sin(a)); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
