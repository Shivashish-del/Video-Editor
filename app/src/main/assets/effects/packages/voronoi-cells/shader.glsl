precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
uniform float uTime;
vec4 sampleAt(vec2 p){return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999)));}
void main(){vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 outColor=c.rgb; float outAlpha=c.a; vec2 g=floor(uv*12.0); vec2 f=fract(uv*12.0); float d=1.0; for(int y=-1;y<=1;y++){for(int x=-1;x<=1;x++){vec2 b=vec2(float(x),float(y)); vec2 r=b+fract(sin(vec2(dot(g+b,vec2(127.1,311.7)),dot(g+b,vec2(269.5,183.3))))*43758.5453)-f; d=min(d,length(r));}} outColor=mix(c.rgb,vec3(d),amount*0.6); gl_FragColor=vec4(clamp(outColor,0.0,1.0),clamp(outAlpha,0.0,1.0));}
