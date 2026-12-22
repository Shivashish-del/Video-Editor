precision mediump float;
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float amount;
void main(){ vec2 p=(vTexSamplingCoord-vec2(0.5))*vec2(2.0,1.2); float yaw=amount*3.1415926; vec3 ray=normalize(vec3(p.x,p.y,1.0)); float lon=atan(ray.x,ray.z)+yaw; float lat=asin(clamp(ray.y,-1.0,1.0)); vec2 uv=vec2(fract(lon/6.283185+0.5),clamp(lat/3.1415926+0.5,0.001,0.999)); gl_FragColor=texture2D(uTexSampler,uv); }
