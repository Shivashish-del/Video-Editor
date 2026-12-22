precision mediump float;
varying vec2 vTexCoord;
uniform sampler2D uTexture;
uniform vec2 offset;
void main() {
  vec2 uv = clamp(vTexCoord, vec2(0.0), vec2(1.0));
  float red = texture2D(uTexture, clamp(uv + offset, vec2(0.0), vec2(1.0))).r;
  vec4 base = texture2D(uTexture, uv);
  float blue = texture2D(uTexture, clamp(uv - offset, vec2(0.0), vec2(1.0))).b;
  gl_FragColor = vec4(red, base.g, blue, base.a);
}
