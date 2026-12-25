package com.framevideoeditor

internal const val MATTE_SHADER = """
float keyDistance(vec3 sample) {
    vec3 hue = sample / max(dot(sample, vec3(1.0)), .001);
    vec3 key = uKeyColor / max(dot(uKeyColor, vec3(1.0)), .001);
    return distance(hue, key);
}

float currentMatte(vec2 at, float shortSide) {
    vec4 sample = texture2D(uFrame, at);
    float coverage = sample.a;
    float luma = dot(sample.rgb, uLuma);
    float distanceFromKey = keyDistance(max(sample.rgb, 0.0));
    if (uRemoval.x > 0.0 && uBackdropAspect <= 0.0) {
        float confidence = texture2D(uPersonMask, vec2(at.x, 1.0 - at.y)).r;
        float feather = mix(.02,.25,uRemoval.y);
        coverage *= mix(1.0,smoothstep(.5-feather,.5+feather,confidence),uRemoval.x);
    } else if (uKeySettings.x > 0.0 && uBackdropAspect <= 0.0) {
        float cutoff = mix(.025,.54,uKeySettings.y);
        coverage *= smoothstep(cutoff,cutoff + mix(.003,.25,uKeySettings.z),distanceFromKey);
    }
    if (uMaskStyle.x > 0.0) {
        vec2 center = (at-.5-.5*uMaskPose.xy)*uSize/shortSide;
        float angle = radians(uMaskPose.w);
        float c = cos(angle);
        float s = sin(angle);
        vec2 point = vec2(c*center.x+s*center.y,-s*center.x+c*center.y);
        float d = uMaskStyle.x < 1.5 ? length(point/vec2(1.2,1.0)) :
            (uMaskStyle.x < 2.5 ? max(abs(point.x)/1.3,abs(point.y)) : abs(point.x)+abs(point.y));
        float radius = .5*uMaskPose.z;
        float fade = uMaskStyle.y * radius + 1.0/shortSide;
        float keep = 1.0-smoothstep(max(0.0,radius-fade),radius,d);
        coverage *= mix(keep,1.0-keep,uMaskStyle.z);
    }
    if (uMatteA.x > 0.0) {
        float colorful = max(sample.r,max(sample.g,sample.b))-min(sample.r,min(sample.g,sample.b));
        float alpha = max(1.0-smoothstep(.012,.10,colorful), smoothstep(.06,.29,distanceFromKey));
        coverage *= mix(1.0, alpha, uMatteA.x);
    }
    if (uMatteA.y > 0.0) coverage *= mix(1.0,smoothstep(.12,.18,distanceFromKey),uMatteA.y);
    if (uMatteA.w > 0.0) coverage *= mix(1.0,smoothstep(.19,.36,luma),uMatteA.w);
    if (uMatteB.x > 0.0) coverage *= mix(1.0,clamp(luma,0.0,1.0),uMatteB.x);
    return coverage;
}

vec4 motionMatte(vec4 color, vec2 uv, float shortSide) {
    if (!any(greaterThan(max(max(uMatteA,uMatteB),uMatteC),vec4(0.0)))) return color;
    if (max(uMatteA.x,uMatteA.z) > 0.0) {
        vec3 key = uKeyColor / max(max(uKeyColor.r,uKeyColor.g),max(uKeyColor.b,.001));
        vec3 cut = min(color.rgb, color.rgb.gbr * .5 + color.rgb.brg * .5 + .065);
        color.rgb = mix(color.rgb, cut, key * max(.84*uMatteA.x,uMatteA.z));
    }
    bool changesAlpha = max(max(uMatteA.x,uMatteA.y),uMatteA.w) > 0.0 ||
        any(greaterThan(uMatteB,vec4(0.0))) || max(uMatteC.x,uMatteC.y) > 0.0;
    if (!changesAlpha) return color;
    float coverage = min(color.a,currentMatte(uv,shortSide));
    float expanded = coverage;
    float shrunk = coverage;
    if (max(uMatteB.y,uMatteB.z) > 0.0) {
        vec2 stepSize = shortSide / uSize * (.004 + .028 * max(uMatteB.y,uMatteB.z));
        for (int i = 0; i < 4; i++) {
            vec2 axis = i == 0 ? vec2(1.0,0.0) : (i == 1 ? vec2(-1.0,0.0) :
                (i == 2 ? vec2(0.0,1.0) : vec2(0.0,-1.0)));
            float nearby = currentMatte(uv + axis * stepSize, shortSide);
            shrunk = min(shrunk,nearby);
            expanded = max(expanded,nearby);
        }
    }
    coverage = mix(coverage,shrunk,uMatteB.y);
    if (uMatteB.w > 0.0) {
        vec2 point = vTexCoord - .5;
        float phase = length(point) > .001 ? fract(atan(point.y,point.x)/6.2831853+.5) : 0.0;
        coverage *= 1.0-smoothstep(1.0-uMatteB.w-.016,1.0-uMatteB.w+.016,phase);
    }
    if (uMatteC.y > 0.0) {
        coverage *= 1.0-smoothstep(1.0-uMatteC.y-.024,1.0-uMatteC.y+.024,vTexCoord.x);
    }
    vec3 rgb = color.rgb / max(color.a,.001);
    float fringe = max(0.0,expanded-shrunk)*uMatteB.z;
    rgb = mix(rgb,vec3(.48,.77,1.0),fringe);
    float finalAlpha = max(coverage,fringe * .64);
    vec3 premult = rgb * finalAlpha;
    float matte = (1.0-finalAlpha)*uMatteC.x;
    return vec4(premult + vec3(.08,.58,.94)*matte,finalAlpha+matte);
}
"""

internal const val MODEL_SHADER = """
float modelBox(vec3 p, vec3 extents) {
    vec3 q = abs(p) - extents;
    return length(max(q, 0.0)) + min(max(q.x,max(q.y,q.z)),0.0);
}
float modelCylinder(vec3 p, float radius, float halfHeight) {
    vec2 q = vec2(length(p.xz)-radius, abs(p.y)-halfHeight);
    return length(max(q,0.0)) + min(max(q.x,q.y),0.0);
}
float modelEllipsoid(vec3 p, vec3 axes) {
    return (length(p / axes) - 1.0) * min(axes.x,min(axes.y,axes.z));
}
float modelStar(vec2 point) {
    float angle = length(point) > .001 ? atan(point.y,point.x) : 0.0;
    float wedge = abs(mod(angle + .9424778,1.256637)-.6283185);
    return length(point) - mix(.27,.64, 1.0-wedge/.6283185);
}
float heartFace(vec2 p) {
    float lobes = min(length(p-vec2(.235,.16)), length(p-vec2(-.235,.16))) - .29;
    vec2 turned = motionRotate(p+vec2(0.0,.16), .785398);
    float point = max(abs(turned.x),abs(turned.y)) - .33;
    return min(lobes,point);
}

float modelField(vec3 p, float mode) {
    if (mode < .5) return modelBox(p,vec3(.65,.34,.32))-.024;
    if (mode < 1.5) return modelBox(p,vec3(.47))-.018;
    if (mode < 2.5) return modelCylinder(p,.38,.58)-.02;
    if (mode < 3.5) return modelEllipsoid(p,vec3(.64,.31,.40));
    if (mode < 5.5) return max(heartFace(p.xy),abs(p.z)-.22)-.045;
    if (mode < 6.5) {
        vec2 q = abs(p.xy);
        float hex = max(q.x,.5*q.x+.866025*q.y) - .49;
        return max(hex,abs(p.z)-.34)-.02;
    }
    if (mode < 7.5) return max(modelBox(p,vec3(.55,.46,.42)),-modelBox(p,vec3(.34,.27,.70)));
    if (mode < 8.5) return (abs(p.x)+abs(p.y)+abs(p.z)-.86)*.57735;
    if (mode < 10.5) {
        float side = max(abs(p.x),abs(p.z)) + .5*p.y - .275;
        return max(side*.73,max(-p.y-.48,p.y-.58));
    }
    if (mode < 11.5) {
        float bounds = max(abs(p.x)-.57,abs(p.y)-.43);
        if (bounds > .08) return bounds;
        float top = dot(texture2D(uFrame, p.xy/vec2(1.14,.86)+.5).rgb,uLuma)*.42-.05;
        return max(bounds,max(p.z-top,-p.z-.19))*.55;
    }
    if (mode < 12.5) {
        return max(abs(length(p.xy)-.425)-.123,abs(p.z)-.135)-.013;
    }
    if (mode < 13.5) return length(p)-.57;
    if (mode < 14.5) return max(modelStar(p.xy)+abs(p.z)*.77,abs(p.z)-.38)*.61;
    if (mode < 15.5) return max(modelStar(p.xy),abs(p.z)-.26)*.65;
    if (mode < 16.5) {
        return min(modelBox(p,vec3(.66,.14,.14)), min(modelBox(p,vec3(.14,.66,.14)),modelBox(p,vec3(.14,.14,.66))))-.019;
    }
    return length(vec2(length(p.xy)-.40,p.z))-.17;
}

vec3 modelUnrotate(vec3 p, float yaw, float pitch) {
    p.xz = motionRotate(p.xz,-yaw);
    p.yz = motionRotate(p.yz,-pitch);
    return p;
}

vec4 modelRay(vec2 point, float mode, float t) {
    float yaw = .53 + .42*sin(t*.73);
    float pitch = .40 + .18*cos(t*.57);
    vec3 origin = modelUnrotate(vec3(point * 1.8,2.5),yaw,pitch);
    vec3 direction = modelUnrotate(normalize(vec3(point*.33,-3.2)),yaw,pitch);
    float distance = 0.0;
    bool hit = false;
    vec3 p = origin;
    for (int i = 0; i < 50; i++) {
        p = origin + direction*distance;
        float bound = modelField(p,mode);
        if (bound < .0035) {
            hit = true;
            break;
        }
        distance += bound*.7;
        if (distance > 4.2) break;
    }
    if (!hit) return vec4(0.0);
    vec2 d = vec2(.006,0.0);
    vec3 normal = normalize(vec3(modelField(p+d.xyy,mode)-modelField(p-d.xyy,mode),
        modelField(p+d.yxy,mode)-modelField(p-d.yxy,mode),
        modelField(p+d.yyx,mode)-modelField(p-d.yyx,mode)) + vec3(.00001));
    float lighting = .26 + .75*max(0.0,dot(normal,normalize(vec3(-.48,.61,.72))));
    float spec = pow(max(0.0,dot(reflect(-normalize(vec3(-.48,.61,.72)),normal),-direction)),24.0)*.16;
    vec2 mapped;
    if (mode > 12.5 && mode < 13.5) {
        vec3 sphere = normalize(p);
        mapped = vec2(fract(atan(sphere.z,sphere.x)/6.283185+.5),asin(clamp(sphere.y,-1.0,1.0))/motionPi+.5);
    } else if (mode > 1.5 && mode < 2.5 && abs(normal.y) < .8) {
        mapped = vec2(fract(atan(p.z,p.x)/6.283185+.5),p.y/1.16+.5);
    } else {
        vec3 axis = abs(normal);
        if (axis.x > axis.y && axis.x > axis.z) mapped = p.zy*.77+.5;
        else if (axis.y > axis.z) mapped = p.xz*.77+.5;
        else mapped = p.xy*.77+.5;
    }
    vec4 cover = texture2D(uFrame,clamp(mapped,0.0,1.0));
    return vec4(cover.rgb*lighting+cover.a*spec,cover.a);
}

vec4 renderModel(vec4 color, vec2 uv, vec2 scale) {
    float mode = uModel.x;
    float amount = uModel.y;
    vec2 point = (uv-.5)/scale;
    vec4 projected;
    if (mode > 3.5 && mode < 4.5) {
        float flip = cos(.8 + uEffectClock*1.8);
        float area = max(.12,abs(flip));
        vec2 face = vec2((uv.x-.5)/area*sign(flip), (uv.y-.5)*(1.0+.48*point.x));
        vec2 at = .5+face;
        projected = texture2D(uFrame,clamp(at,0.0,1.0))*motionInside(at);
        projected.rgb *= .57+.43*area;
    } else if (mode > 8.5 && mode < 9.5) {
        vec2 diagonal = normalize(vec2(1.0,-.83));
        float fold = dot(point,diagonal)-.17;
        float arc = max(0.0,fold);
        vec2 at = uv-diagonal*(arc + .28*sin(arc*6.2))*scale;
        projected = texture2D(uFrame,clamp(at,0.0,1.0))*motionInside(at);
        projected.rgb *= 1.0-.48*smoothstep(0.0,.24,arc);
        projected *= 1.0-smoothstep(.26,.35,arc);
    } else if (mode > 17.5) {
        float distance = max(.012,length(point));
        float angle = atan(point.y+.00001,point.x);
        vec2 at = fract(vec2(angle/6.283185 + .5, .19/distance+uEffectClock*.55));
        projected = texture2D(uFrame,at);
        projected.rgb *= smoothstep(.024,.31,distance);
    } else {
        projected = modelRay(point,mode,uEffectClock);
    }
    return mix(color,projected,amount);
}
"""
