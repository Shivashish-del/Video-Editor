precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float separation;
void main() {
  vec2 uv = clamp(vTexSamplingCoord, vec2(0.0), vec2(1.0));
  vec2 offset = vec2(separation, 0.0);
  float red = texture2D(uTexSampler, clamp(uv + offset, vec2(0.0), vec2(1.0))).r;
  vec4 base = texture2D(uTexSampler, uv);
  float blue = texture2D(uTexSampler, clamp(uv - offset, vec2(0.0), vec2(1.0))).b;
  gl_FragColor = vec4(red, base.g, blue, base.a);
}
