precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float amount;
vec4 sampleAt(vec2 p){ return texture2D(uTexSampler,clamp(p,vec2(0.001),vec2(0.999))); }
void main(){ vec2 uv=clamp(vTexSamplingCoord,vec2(0.0),vec2(1.0)); vec4 c=sampleAt(uv); vec3 uColor=c.rgb; float y=dot(c.rgb,vec3(0.2126,0.7152,0.0722)); float sh=(1.0-smoothstep(0.15,0.65,y)); float hi=smoothstep(0.35,0.9,y); uColor=clamp(c.rgb+vec3(amount*0.22*sh-amount*0.12*hi),0.0,1.0); gl_FragColor=vec4(clamp(uColor,0.0,1.0),c.a); }
