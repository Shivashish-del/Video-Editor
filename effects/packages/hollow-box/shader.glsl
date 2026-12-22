precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float amount;
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=texture2D(uTexSampler,uv); vec2 p=(uv-vec2(0.5))*vec2(1.0,1.35); float d=max(abs(p.x)-0.24,abs(p.y)-0.29); float inner=max(abs(p.x)-0.18,abs(p.y)-0.23); d=max(d,-inner); float fill=1.0-smoothstep(-0.008,0.008,d); float edge=1.0-smoothstep(0.008,0.022,abs(d)); float light=0.55+0.45*max(0.0,dot(normalize(vec2(p.x+0.25,p.y+0.4)),normalize(vec2(-0.4,0.8)))); vec3 objectColor=vec3(0.14,0.82,0.72)*light+edge*0.28; vec3 outColor=mix(c.rgb,objectColor,fill*amount); gl_FragColor=vec4(outColor,c.a); }
