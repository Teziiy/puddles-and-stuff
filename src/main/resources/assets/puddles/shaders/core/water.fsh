#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:globals.glsl>

// Puddle shape (only its alpha is used), the finished frame, and its depth.
uniform sampler2D Sampler0;
uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
// Recent footsteps/landings: xy camera-relative position, z seconds since, w strength (0 = none).
uniform sampler2D Impacts;
// Row 1 of Impacts holds the player's settings (from /puddle settings):
// P0 = (reflection strength, surface ripples, rain ripples, footstep waves)
// P1 = (puddle depth, night light streaks, splash marks, shimmer)
vec4 P0;
vec4 P1;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec2 texCoord0;
layout(location = 3) in vec4 vertexColor;   // rg: offset to the last footstep, b: seconds since it / 3, a: how full
layout(location = 4) in vec3 relPos;        // camera-relative world position
layout(location = 9) flat in vec2 features;   // x: night light streaks on, y: splash marks on
layout(location = 8) in vec2 localPos;          // -1..1 across the quad, 0 in the middle
layout(location = 7) flat in float deepness;   // 0..1 how deep this water is
layout(location = 6) flat in float rainAmount; // 0..1 rain falling on this water
layout(location = 5) flat in vec3 puddleInfo; // x: seed 0..1, y: 1 for wall bands / corners, z: footstep strength

layout(location = 0) out vec4 fragColor;

float ndcDepth(float d) {
#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    return d;
#else
    return d * 2.0 - 1.0;
#endif
}

// Small, slowly moving ripples: returns the slope of the water surface.
vec2 ripples(vec2 p, float t) {
    vec2 s = vec2(0.0);
    s += vec2(0.8, 0.6)   * cos(dot(p, vec2(0.8, 0.6))   * 7.0  + t * 1.3) * 0.006;
    s += vec2(-0.5, 0.86) * cos(dot(p, vec2(-0.5, 0.86)) * 11.0 + t * 1.9) * 0.004;
    s += vec2(0.2, -0.98) * cos(dot(p, vec2(0.2, -0.98)) * 17.0 + t * 2.6) * 0.0025;
    s += vec2(-0.93, -0.37) * cos(dot(p, vec2(-0.93, -0.37)) * 27.0 + t * 3.3) * 0.0015;
    return s;
}

// Smooth value noise, for an irregular, slowly drifting waterline.
float hash12(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x), mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.07 + vec2(17.1, 9.2);
        a *= 0.5;
    }
    return v;
}

// Raindrops: drops land at random spots and times on a fine grid; each sends one small ring out.
// Returns the surface slope they add.
vec2 rainRipples(vec2 p, float t, float amount) {
    vec2 s = vec2(0.0);
    float cell = 0.42;
    vec2 gi = floor(p / cell);
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 c = gi + vec2(float(i), float(j));
            if (hash12(c + 0.37) > 0.25 + 0.75 * amount) {
                continue; // light rain: fewer spots get drops
            }
            vec2 center = (c + 0.15 + 0.7 * vec2(hash12(c + 3.1), hash12(c + 7.7))) * cell;
            float period = 0.9 + 1.3 * hash12(c + 11.3) / (0.4 + amount);
            float age = fract(t / period + hash12(c + 5.5)) * period;
            vec2 d = p - center;
            float r = length(d);
            float x = r - age * 0.32;
            float env = exp(-x * x / 0.0015) * exp(-age * 2.6) * (0.6 + 0.4 * hash12(c + 9.9));
            float k = 62.0;
            s += (r > 1.0e-4 ? d / r : vec2(0.0)) * (-0.0011 * env * k * sin(k * x));
        }
    }
    return s * amount;
}

// The atlas is sampled without smoothing; blend the 4 nearest texels so the rim isn't a pixel staircase.
float smoothAlpha(vec2 uv) {
    vec2 size = vec2(textureSize(Sampler0, 0));
    vec2 p = uv * size - 0.5;
    vec2 f = fract(p);
    vec2 base = (floor(p) + 0.5) / size;
    vec2 dx = vec2(1.0 / size.x, 0.0);
    vec2 dy = vec2(0.0, 1.0 / size.y);
    float a = texture(Sampler0, base).a;
    float b = texture(Sampler0, base + dx).a;
    float c = texture(Sampler0, base + dy).a;
    float d = texture(Sampler0, base + dx + dy).a;
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

// A little blur on top: widens the soft edge so the outline never shows texel steps.
float softAlpha(vec2 uv) {
    vec2 t = 1.2 / vec2(textureSize(Sampler0, 0));
    return (smoothAlpha(uv) * 2.0
        + smoothAlpha(uv + vec2(t.x, 0.0)) + smoothAlpha(uv - vec2(t.x, 0.0))
        + smoothAlpha(uv + vec2(0.0, t.y)) + smoothAlpha(uv - vec2(0.0, t.y))) / 6.0;
}

// Depth of the bowl under a deep puddle at an offset (in blocks, xz) from this pixel: deepest in
// the middle, sloping smoothly up to the shore. Uses the puddle's own shape texture.
float floorDepth(vec2 off, mat2 toUv, mat2 toLocal) {
    vec2 lp = localPos + toLocal * off;
    if (abs(lp.x) > 0.98 || abs(lp.y) > 0.98) {
        return 0.0; // outside this puddle's patch of the atlas
    }
    float b = clamp(smoothAlpha(texCoord0 + toUv * off) / 0.8, 0.0, 1.0);
    float r = 1.0 - smoothstep(0.0, 0.85, length(lp));
    float v = b * r;
    v = v * v * (3.0 - 2.0 * v);
    return vertexColor.a * (0.03 * b + 0.28 * deepness * v) * P1.x;
}

void main() {
    P0 = texelFetch(Impacts, ivec2(0, 1), 0);
    P1 = texelFetch(Impacts, ivec2(1, 1), 0);
    float mask = softAlpha(texCoord0);
    if (vertexColor.a <= 0.0) {
        discard;
    }

    vec2 screen = gl_FragCoord.xy / ScreenSize;
    float seed = puddleInfo.x;
    bool band = puddleInfo.y > 0.5;

    // World position (wrapped to keep precision) for ripples that stay put as you move.
    vec3 world = relPos + vec3(CameraBlockPos % 4096) - CameraOffset;
    float time = GameTime * 1200.0;
    mat2 dW0 = mat2(dFdx(world.xz), dFdy(world.xz));
    mat2 invW0 = abs(determinant(dW0)) > 1.0e-12 ? inverse(dW0) : mat2(0.0);
    mat2 toUv = mat2(dFdx(texCoord0), dFdy(texCoord0)) * invW0;
    mat2 toLocal = mat2(dFdx(localPos), dFdy(localPos)) * invW0;
    vec2 slope = ripples(world.xz, time) * P0.y;
    float surge = 0.0; // how much a passing wave lifts the water here
    if (rainAmount > 0.0) {
        slope += rainRipples(mod(world.xz, 256.0), time, rainAmount) * P0.z;
    }

    // Footstep: a dip and rebound where the foot landed, and a packet of rings running outward,
    // slowing and fading as they spread.
    // Every recent step makes its own waves, and they all run at once and overlap.
    float splashWet = 0.0; // water thrown out by recent steps, soaking the ground around
    for (int n = 0; n < 96; n++) {
        vec4 imp = texelFetch(Impacts, ivec2(n, 0), 0);
        float age = imp.z;
        float strength = imp.w * P0.w;
        vec2 toImpact = imp.xy - relPos.xz;              // impact minus this pixel, in blocks
        float d2 = dot(toImpact, toImpact);
        if (strength <= 0.0 || d2 > 36.0) {
            continue;
        }
        // The water a step throws out lands around it and soaks in, drying over ~20 seconds.
        float reach = (0.6 + 1.0 * deepness) * strength;
        float spot = (1.0 - smoothstep(reach * 0.5, reach, sqrt(d2))) * (1.0 - smoothstep(3.0, 20.0, age));
        splashWet = max(splashWet, min(spot * P1.z, 1.0));
        if (age > 3.4) {
            continue;
        }
        float r = length(toImpact);
        vec2 outward = r > 1.0e-4 ? -toImpact / r : vec2(0.0);
        // Deeper water carries bigger waves that take longer to settle.
        float decay = exp(-age * (1.6 - 0.9 * deepness)) * strength * (1.0 + 1.8 * deepness);
        // Deep puddles also slosh as a whole: long standing waves rocking across the basin.
        float rock = deepness * strength * exp(-age * 0.8) * cos(age * 4.2) * 0.012;
        slope += rock * vec2(cos(world.x * 2.6 + seed * 20.0), cos(world.z * 2.2 + seed * 31.0));
        float front = age * (0.55 + 0.35 * exp(-age));
        float x = r - front;
        float env = exp(-x * x / (0.004 + 0.03 * age)) / (1.0 + r * 3.0);
        float k = 34.0 - age * 6.0;
        float ring = 0.0028 * env * decay;
        // The wave crest lifts the water: where it reaches the shore it spills a little way out.
        surge += env * decay * 2.0 + exp(-r * r / 0.05) * decay * 0.25 * max(cos(age * 14.0), 0.0) * exp(-age * 2.0);
        // The body of water itself sloshes: a broad swell of displaced water runs out from where you
        // stepped and back again, a few times, dying away. It lifts and drops the water level, so
        // the shoreline itself bulges out, pulls back and changes shape - far more in deep water.
        float bulk = (0.15 + 0.85 * deepness) * strength * exp(-age * 0.7);
        float phase = age * 3.3 - r * 2.4;
        float swell = bulk * cos(phase) * min(r * 1.5, 1.0) * 0.2;
        surge += swell;
        // Tilt the surface with it, so the reflection rolls with the moving water.
        slope += outward * (bulk * sin(phase) * 2.4 * min(r * 1.5, 1.0) * 0.004);
        slope += outward * (-ring * k * sin(k * x));
        float c = exp(-r * r / 0.02);
        float bob = 0.006 * decay * cos(age * 14.0) * exp(-age * 2.0);
        slope += outward * (bob * c * (-2.0 * r / 0.02));
    }

    vec3 normal = normalize(vec3(-slope.x, 1.0, -slope.y));

    // The ground seen through the water. Big puddles sit in a real-looking bowl: the view ray is
    // bent into the water and followed down to the curved floor, and the ground texture is shown
    // at the spot it hits. The far slope faces you and the near slope hides, so it reads as concave.
    float basin0 = clamp(mask / 0.8, 0.0, 1.0);
    vec3 into = refract(normalize(relPos), vec3(0.0, 1.0, 0.0), 0.75);
    float down = max(-into.y, 0.2);
    float s0 = 0.0;
    float fd = 0.0;
    for (int i = 0; i < 8; i++) {
        fd = floorDepth(into.xz * s0, toUv, toLocal);
        s0 = mix(s0, fd / down, 0.6); // damped, so steep slopes don't jump about
    }
    vec2 hitOff = into.xz * s0;
    float hl = length(hitOff);
    if (hl > 0.5) {
        hitOff *= 0.5 / hl;
    }
    // Slope of the floor there, for shading its sides.
    float e = 0.12;
    float gx = floorDepth(hitOff + vec2(e, 0.0), toUv, toLocal) - floorDepth(hitOff - vec2(e, 0.0), toUv, toLocal);
    float gz = floorDepth(hitOff + vec2(0.0, e), toUv, toLocal) - floorDepth(hitOff - vec2(0.0, e), toUv, toLocal);
    vec3 floorN = normalize(vec3(gx, 2.0 * e, gz));
    // The ground texture at the floor spot is the block top straight above it.
    vec4 bc0 = ProjMat * ModelViewMat * vec4(relPos + vec3(hitOff.x, 0.0, hitOff.y), 1.0);
    vec2 seen = bc0.w > 0.0 ? bc0.xy / bc0.w * 0.5 + 0.5 : screen;
    {
        // Don't pull in anything standing in front of the water there (legs, mobs, grass).
        vec4 sv0 = inverse(ProjMat) * vec4(seen * 2.0 - 1.0, ndcDepth(texture(SceneDepth, clamp(seen, 0.001, 0.999)).r), 1.0);
        float surfaceZ = (ModelViewMat * vec4(relPos, 1.0)).z;
        if (sv0.z / sv0.w > surfaceZ + 0.05) {
            seen = screen;
        }
    }
    vec2 bent = clamp(seen + slope * 0.6, vec2(0.001), vec2(0.999));
    // Light the bowl: slopes facing the sky/sun brighter, the bottom a little shadowed, and a
    // light touch of absorption through the water - not a dark hole.
    float lam = max(dot(floorN, normalize(vec3(0.35, 0.85, 0.4))), 0.0);
    float shade = (0.82 + 0.18 * lam) * (1.0 - 0.15 * clamp(fd / 0.28, 0.0, 1.0));
    shade = mix(1.0, shade, clamp(fd / 0.06, 0.0, 1.0));
    vec3 ground = texture(SceneColor, bent).rgb * shade * exp(-fd * vec3(0.9, 0.7, 0.6));
    float bowl = clamp(fd / max(0.28 * vertexColor.a, 1.0e-3), 0.0, 1.0);

    vec3 viewDir = normalize(relPos);
    vec3 refl = reflect(viewDir, normal);

    mat4 viewProj = ProjMat * ModelViewMat;
    mat4 invProj = inverse(ProjMat);

    // March the mirrored ray through the frame until it passes behind something drawn there.
    vec3 skyFallback = min(FogColor.rgb * 1.08 + vec3(0.05), vec3(1.0));
    vec3 hitColor = skyFallback;
    float found = 0.0;
    float t = 0.08;
    vec3 prev = relPos;
    vec2 skyUV = vec2(-1.0);
    vec2 hitUV = vec2(-1.0);
    for (int i = 0; i < 48; i++) {
        vec3 p = relPos + refl * t;
        vec4 clip = viewProj * vec4(p, 1.0);
        if (clip.w <= 0.0) {
            break;
        }
        vec3 ndc = clip.xyz / clip.w;
        vec2 uv = ndc.xy * 0.5 + 0.5;
        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
            break;
        }
        float rayZ = (ModelViewMat * vec4(p, 1.0)).z;
        vec4 sv = invProj * vec4(ndc.xy, ndcDepth(texture(SceneDepth, uv).r), 1.0);
        float sceneZ = sv.z / sv.w;
        // Nothing drawn here but sky: remember it, the mirror shows the real sky (and sun, moon, clouds).
        if (abs(sv.w) < 1.0e-6 || -sceneZ > 900.0) {
            skyUV = uv;
        }
        float behind = sceneZ - rayZ;           // > 0: the ray went behind the surface drawn here
        float thickness = 0.35 + t * 0.08;
        if (behind > 0.0 && behind < thickness) {
            // Refine between the last two points.
            vec3 a = prev;
            vec3 b = p;
            for (int j = 0; j < 5; j++) {
                vec3 m = (a + b) * 0.5;
                vec4 mc = viewProj * vec4(m, 1.0);
                vec3 mn = mc.xyz / mc.w;
                vec2 muv = mn.xy * 0.5 + 0.5;
                vec4 msv = invProj * vec4(mn.xy, ndcDepth(texture(SceneDepth, muv).r), 1.0);
                if (msv.z / msv.w - (ModelViewMat * vec4(m, 1.0)).z > 0.0) {
                    b = m;
                } else {
                    a = m;
                }
            }
            vec4 bc = viewProj * vec4(b, 1.0);
            vec2 huv = (bc.xy / bc.w) * 0.5 + 0.5;
            vec2 edge = smoothstep(vec2(0.0), vec2(0.08), huv) * (1.0 - smoothstep(vec2(0.92), vec2(1.0), huv));
            float fade = edge.x * edge.y * (1.0 - smoothstep(24.0, 48.0, t));
            hitColor = mix(skyFallback, texture(SceneColor, huv).rgb, fade);
            hitUV = huv;
            found = fade;
            break;
        }
        prev = p;
        t *= 1.13;
        t += 0.04;
    }

    // At night, lamps, torches and lit windows reflect as bright streaks stretched toward you,
    // like lights on a wet street.
    float night = (1.0 - smoothstep(0.06, 0.3, dot(FogColor.rgb, vec3(0.299, 0.587, 0.114)))) * P1.y;
    if (night > 0.0 && hitUV.x >= 0.0) {
        vec3 glow = vec3(0.0);
        for (int i = -5; i <= 5; i++) {
            vec3 c = texture(SceneColor, clamp(hitUV + vec2((slope.x) * 0.2, float(i) * 0.011), vec2(0.001), vec2(0.999))).rgb;
            glow = max(glow, max(c - 0.5, vec3(0.0)) * (1.0 - abs(float(i)) / 6.0));
        }
        hitColor += glow * night * 1.8 * found;
    }

    if (found < 1.0 && skyUV.x >= 0.0) {
        vec2 e = smoothstep(vec2(0.0), vec2(0.05), skyUV) * (1.0 - smoothstep(vec2(0.95), vec2(1.0), skyUV));
        hitColor = mix(hitColor, texture(SceneColor, skyUV).rgb, (1.0 - found) * e.x * e.y);
    }

    // Fresnel (Schlick, water): from above you see through it, across it it's a mirror.
    float cosView = clamp(dot(-viewDir, normal), 0.0, 1.0);
    // Puddles are a thin film over dark ground, so they read as shiny from any angle.
    float fresnel = min(1.0, (0.34 + 0.64 * pow(1.0 - cosView, 3.0)) * P0.x);

    // Wet ground under clear water: darker and a little richer in colour.
    vec3 wetGround = pow(ground, vec3(1.25)) * 0.78;
    float lum = dot(wetGround, vec3(0.299, 0.587, 0.114));
    wetGround = mix(vec3(lum), wetGround, 1.15);

    // A touch brighter than what it mirrors: still water has a slight sheen.
    vec3 mirrored = min(hitColor * 1.08 + 0.03, vec3(1.0));
    // Deep water hides the ground beneath it and mirrors more.
    fresnel = min(1.0, fresnel + 0.06 * deepness * bowl);
    vec3 color = mix(wetGround, mirrored, fresnel);

    // Shimmer: only on some open puddles, faint bright bands drifting across at low viewing angles.
    float shimmerOn = (!band && seed < 0.35) ? 1.0 : 0.0;
    float grazing = pow(1.0 - cosView, 3.0);
    vec2 sd = vec2(cos(seed * 50.0), sin(seed * 50.0));
    float wave = sin(dot(world.xz, sd) * 3.2 - time * 1.2 + (slope.x - slope.y) * 260.0);
    float shimmer = pow(max(wave, 0.0), 12.0) * grazing * shimmerOn;
    color += vec3(0.95, 0.97, 1.0) * shimmer * 0.16 * P1.w;

    // Soft rim: let the edge of the puddle fade into the surrounding wet ground.
    float creep;
    if (band) {
        // Wall bands: an uneven, slowly wandering waterline. Based on world position only, so
        // neighbouring bands still meet up exactly.
        creep = 0.16 * sin(world.x * 1.7 + world.z * 0.9 + time * 0.22)
              + 0.11 * sin(world.z * 3.1 - world.x * 1.3 - time * 0.31)
              + 0.07 * sin((world.x - world.z) * 6.3 + time * 0.47)
              + 0.04 * sin((world.x + world.z) * 11.0 - time * 0.6);
    } else {
        // Open puddles: each has its own lobes, directions and pace, so they all spread and
        // retreat differently - slow, but clearly changing shape.
        float a1 = seed * 6.283;
        float a2 = fract(seed * 7.13) * 6.283;
        float a3 = fract(seed * 13.7) * 6.283;
        float sp = 0.6 + fract(seed * 3.7) * 0.8;
        vec2 d1 = vec2(cos(a1), sin(a1));
        vec2 d2 = vec2(cos(a2), sin(a2));
        vec2 d3 = vec2(cos(a3), sin(a3));
        creep = 0.22 * sin(dot(world.xz, d1) * (1.6 + seed) + time * 0.21 * sp + seed * 40.0)
              + 0.15 * sin(dot(world.xz, d2) * (3.0 + seed * 2.0) - time * 0.33 * sp + seed * 17.0)
              + 0.08 * sin(dot(world.xz, d3) * 6.5 + time * 0.5 * sp)
              + 0.06 * sin(time * 0.12 * sp + seed * 9.0); // the whole puddle breathes a little
    }
    // The texture's solid middle is ~0.8 alpha: normalise so the shift only ever moves the rim.
    // Real puddles are shaped by the ground: water pools in the tiny dips first, so the waterline
    // has fingers, coves and dry islands. A hidden micro-terrain (three scales of bumps, world-based
    // so wall bands still join up) is flooded up to a water level; the texture only sets the basin.
    // Snap the shape to the world's texture pixels (16 per block), so the waterline steps along
    // the same grid as the ground instead of being a smooth sticker shape.
    vec2 wq = (floor(world.xz * 16.0) + 0.5) / 16.0;
    mat2 dWorld = mat2(dFdx(world.xz), dFdy(world.xz));
    mat2 dUv = mat2(dFdx(texCoord0), dFdy(texCoord0));
    vec2 uvq = texCoord0;
    if (abs(determinant(dWorld)) > 1.0e-12) {
        uvq = texCoord0 + dUv * inverse(dWorld) * (wq - world.xz);
    }
    float basin = clamp(softAlpha(uvq) / 0.8, 0.0, 1.0);
    basin = basin * basin * (3.0 - 2.0 * basin);
    vec2 wn = mod(wq, 256.0);
    float seep = time * 0.012;                                  // the ground map drifts very slowly
    vec2 own = band ? vec2(0.0) : vec2(seed * 31.0, seed * 17.0);
    float ground3 = 0.55 * fbm(wn * 1.15 + own)
                  + 0.30 * fbm(wn * 3.6 + vec2(seep, -seep * 0.7) + 11.0)
                  + 0.15 * fbm(wn * 10.0 - vec2(seep * 1.3, seep) + 47.0);
    float height = basin * (band ? 1.15 : 1.25) - ground3 * 1.7;
    // Water level: rises with how full the puddle is, and breathes very slowly.
    float fill = vertexColor.a;
    float level = 0.5 - 0.95 * sqrt(fill) + 0.03 * sin(time * 0.21 + seed * 40.0) + creep * 0.05;
    // Waves only move water that's there: they push the shore about within the puddle's own
    // margin, never flood the whole patch.
    float depth = height - level + surge * (band ? 0.6 : 1.0) * smoothstep(0.0, 0.35, basin0);
    float water = step(0.0, depth); // hard pixel edge, like the rest of the world
    // Shallow water at the edge is see-through: just darker wet ground. Only the deeper middle
    // turns into a proper mirror, so there's no drawn-on border.
    // Only the outermost pixel or so of water is shallow and see-through.
    float deep = smoothstep(0.0, 0.06, depth);
    vec3 edgeGround = wetGround;
    // ...but only away from the shore: the shallow rim still shows the ground.
    color = mix(edgeGround, color, deep);
    mask = water * min(1.0, fill * 3.0);
    if (mask < 0.004) {
        // Dry ground just past the waterline: where splashed-out water landed it soaks in as a
        // soft, slightly darker damp patch hugging the shore, fading as it dries. Never far out,
        // and faded well before the edge of this puddle's patch.
        float nearShore = smoothstep(-0.3, -0.02, depth);
        float inPatch = 1.0 - smoothstep(0.7, 0.95, max(abs(localPos.x), abs(localPos.y)));
        float patchy = smoothstep(0.3, 0.7, fbm(wq * 3.0 + seed * 13.0));
        float wetHere = splashWet * nearShore * inPatch * patchy;
        if (wetHere <= 0.0 || band) {
            discard;
        }
        vec4 wetColor = vec4(texture(SceneColor, screen).rgb * 0.72, wetHere * 0.5);
        fragColor = apply_fog(wetColor, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
        return;
    }
    vec4 outColor = vec4(color, mask);
    fragColor = apply_fog(outColor, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
