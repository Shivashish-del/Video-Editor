precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float amount;
void main(){ vec2 uv=vTexSamplingCoord; uv.x=fract(uv.x+amount); uv.y=clamp(uv.y,0.001,0.999); gl_FragColor=texture2D(uTexSampler,uv); }
