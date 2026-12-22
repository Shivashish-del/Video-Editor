precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float intensity;
uniform float radius;
void main() {
  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
  float distanceFromCenter = distance(vTexSamplingCoord, vec2(0.5));
  float shade = smoothstep(radius, radius + 0.45, distanceFromCenter) * clamp(intensity, 0.0, 1.0);
  gl_FragColor = vec4(color.rgb * (1.0 - shade), color.a);
}
