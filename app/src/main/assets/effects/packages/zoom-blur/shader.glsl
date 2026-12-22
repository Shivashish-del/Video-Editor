precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform vec2 uTexelStep;
uniform float style;
uniform float amount;
uniform float radius;
uniform float angle;
vec4 sampleAt(vec2 p) { return texture2D(uTexSampler, clamp(p, vec2(0.001), vec2(0.999))); }
void main() {
  vec2 uv = vTexSamplingCoord;
  vec4 center = sampleAt(uv);
  vec2 axis = vec2(cos(angle), sin(angle)) * uTexelStep * radius;
  vec4 blur = center;
  if (style < 0.5) {
    blur = (sampleAt(uv + uTexelStep*vec2(-1.0,-1.0)) + sampleAt(uv + uTexelStep*vec2(0.0,-1.0)) + sampleAt(uv + uTexelStep*vec2(1.0,-1.0)) + sampleAt(uv + uTexelStep*vec2(-1.0,0.0)) + center + sampleAt(uv + uTexelStep*vec2(1.0,0.0)) + sampleAt(uv + uTexelStep*vec2(-1.0,1.0)) + sampleAt(uv + uTexelStep*vec2(0.0,1.0)) + sampleAt(uv + uTexelStep*vec2(1.0,1.0))) / 9.0;
  } else if (style < 1.5) {
    blur = (sampleAt(uv-axis) + sampleAt(uv+axis) + center*2.0) * 0.25;
  } else if (style < 2.5 || style > 5.5 && style < 6.5) {
    blur = (sampleAt(uv-axis) + sampleAt(uv-axis*0.66) + sampleAt(uv-axis*0.33) + center + sampleAt(uv+axis*0.33) + sampleAt(uv+axis*0.66) + sampleAt(uv+axis)) / 7.0;
  } else if (style < 3.5) {
    vec4 soft = (sampleAt(uv-axis) + sampleAt(uv+axis) + center) / 3.0;
    float edge = smoothstep(0.12, 0.52, distance(uv, vec2(0.5)));
    blur = mix(center, soft, edge);
  } else if (style < 4.5) {
    vec4 sum = center;
    for (int i=0; i<8; i++) {
      float a = float(i) * 0.785398;
      sum += sampleAt(uv + vec2(cos(a),sin(a)) * uTexelStep * radius);
    }
    blur = sum / 9.0;
  } else if (style < 5.5) {
    vec4 soft = (sampleAt(uv-axis) + sampleAt(uv+axis) + center) / 3.0;
    float mask = 1.0 - smoothstep(0.2, 0.65, distance(uv, vec2(0.5)));
    blur = mix(center, soft, mask);
  } else if (style < 7.5) {
    vec4 sum = center;
    for (int i=0; i<8; i++) {
      float f = float(i) / 8.0;
      float a = f * 6.283185;
      sum += sampleAt(uv + vec2(cos(a),sin(a)) * uTexelStep * radius * (0.35 + f));
    }
    blur = sum / 9.0;
  } else if (style < 8.5) {
    vec4 sum = center;
    for (int i=1; i<=4; i++) {
      float f=float(i);
      sum += sampleAt(uv + uTexelStep*vec2(f,0.0)*radius*0.25) + sampleAt(uv - uTexelStep*vec2(f,0.0)*radius*0.25);
      sum += sampleAt(uv + uTexelStep*vec2(0.0,f)*radius*0.25) + sampleAt(uv - uTexelStep*vec2(0.0,f)*radius*0.25);
    }
    blur = sum / 17.0;
  } else if (style < 9.5) {
    vec4 soft = (sampleAt(uv-axis) + sampleAt(uv+axis) + center) / 3.0;
    blur = center + (center-soft) * amount;
  } else if (style < 10.5) {
    vec2 radial = uv - vec2(0.5);
    vec4 sum = center;
    for (int i=1; i<=8; i++) {
      float a = angle * float(i) * 0.125;
      float c = cos(a); float s = sin(a);
      vec2 turn = vec2(radial.x*c-radial.y*s, radial.x*s+radial.y*c);
      sum += sampleAt(vec2(0.5) + turn);
    }
    blur = sum / 9.0;
  } else if (style < 11.5) {
    vec4 soft = (sampleAt(uv-axis) + sampleAt(uv+axis) + center) / 3.0;
    blur = center + (center-soft) * amount;
  } else {
    vec2 radial = uv - vec2(0.5);
    vec4 sum = center;
    for (int i=1; i<=8; i++) sum += sampleAt(uv - radial * amount * float(i) * 0.0125);
    blur = sum / 9.0;
  }
  gl_FragColor = vec4(clamp(blur.rgb, 0.0, 1.0), center.a);
}
