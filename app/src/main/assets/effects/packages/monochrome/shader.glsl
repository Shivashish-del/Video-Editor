precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float amount;
void main() {
  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
  float luminance = dot(color.rgb, vec3(0.2126, 0.7152, 0.0722));
  gl_FragColor = vec4(mix(color.rgb, vec3(luminance), clamp(amount, 0.0, 1.0)), color.a);
}
