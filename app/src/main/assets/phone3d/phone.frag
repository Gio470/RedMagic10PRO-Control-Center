#version 300 es
// Draws every part of the phone model. Each part reflects a small photo studio that is described
// here in code, and uKind says what else it does: glow, show the fan's light, blur at speed. The
// kinds are named in scripts/make_phone_model.py and numbered in ui/phone3d/PhoneModel.kt.
precision highp float;

in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
in vec3 vBody;

uniform vec3 uEye;
uniform vec4 uBase;
uniform float uMetal;
uniform float uRough;
uniform int uKind;

// The fan's light ring: its place in the phone, a colour for each quarter, how bright it is, how
// far round the pattern has turned, and how much of the ring a moving wave leaves dark.
uniform vec3 uFanCentre;
uniform vec3 uFanA;
uniform vec3 uFanB;
uniform vec3 uFanC;
uniform vec3 uFanD;
uniform float uFanLevel;
uniform float uFanTurn;
uniform float uFanComet;

uniform vec3 uLogoColor;
uniform float uLogoLevel;

// The shoulder triggers' lights.
uniform vec3 uTriggerColor;
uniform float uTriggerLevel;

// How much of the rotor is lost to blur, and how far that blur has turned.
uniform float uBlur;
uniform float uBlurTurn;

// The picture on the phone's screen.
uniform sampler2D uScreen;

out vec4 fragColor;

const float TAU = 6.2831853;

const int LED_FAN = 1;
const int LED_LOGO = 2;
const int DISPLAY = 3;
const int FAN_BLUR = 4;
const int GLOW_FAN = 5;
const int GLOW_LOGO = 6;
const int GLASS = 7;
const int FAN_CAVITY = 8;
const int LED_TRIGGER = 9;
const int GLOW_TRIGGER = 10;

// The lit part of the screen, width over height, as scripts/make_phone_model.py cuts it.
const float SCREEN_SHAPE = 0.4538;

// Three lamps: a wide one high on the left, a tall strip on the right, a bar behind and above.
// Each is the direction to its middle and the two directions across its face.
const vec3 KEY_C = vec3(-0.5014, 0.6217, 0.6017);
const vec3 KEY_U = vec3(0.7682, 0.0, 0.6402);
const vec3 KEY_V = vec3(0.3980, 0.7832, -0.4776);
const vec3 FILL_C = vec3(0.7990, 0.0499, 0.5993);
const vec3 FILL_U = vec3(0.6000, 0.0, -0.8000);
const vec3 FILL_V = vec3(-0.0400, 0.9988, -0.0300);
const vec3 RIM_C = vec3(0.1502, 0.5507, -0.8211);
const vec3 RIM_U = vec3(-0.9837, 0.0, -0.1799);
const vec3 RIM_V = vec3(-0.0991, 0.8347, 0.5417);

// How much of a lamp shows in direction d. A rougher surface sees it with softer edges.
float lamp(vec3 d, vec3 c, vec3 u, vec3 v, vec2 size, float soft) {
    float along = dot(d, c);
    vec2 p = vec2(dot(d, u), dot(d, v)) / max(along, 0.05);
    vec2 edge = vec2(1.0) - smoothstep(size - soft, size + soft, abs(p));
    return edge.x * edge.y * smoothstep(0.0, 0.2, along);
}

// What a surface of the given roughness sees of the studio in direction d.
vec3 studio(vec3 d, float rough) {
    float soft = 0.03 + 0.25 * rough + 1.2 * rough * rough;
    vec3 col = mix(vec3(0.07, 0.07, 0.08), vec3(0.50, 0.51, 0.54), smoothstep(-0.6, 0.9, d.y));
    col += vec3(2.4, 2.35, 2.25) * lamp(d, KEY_C, KEY_U, KEY_V, vec2(0.60, 0.34), soft);
    col += vec3(1.3, 1.34, 1.4) * lamp(d, FILL_C, FILL_U, FILL_V, vec2(0.16, 0.85), soft);
    col += vec3(1.7) * lamp(d, RIM_C, RIM_U, RIM_V, vec2(0.90, 0.14), soft);
    return col;
}

// The light that falls on a matt surface facing n.
vec3 irradiance(vec3 n) {
    vec3 col = mix(vec3(0.38), vec3(0.66), n.y * 0.5 + 0.5);
    col += vec3(0.45, 0.44, 0.42) * max(dot(n, KEY_C), 0.0);
    col += vec3(0.15) * max(dot(n, FILL_C), 0.0);
    col += vec3(0.16) * max(n.z, 0.0);
    return col;
}

// Light to screen colour: bright values roll off instead of clipping.
vec3 encode(vec3 c) {
    vec3 over = max(c - 0.8, 0.0) / 0.2;
    vec3 soft = min(c, vec3(0.8)) + 0.2 * over / (1.0 + over);
    return pow(max(soft, 0.0), vec3(0.4545));
}

float quarter(float q, float centre) {
    float d = abs(q - centre);
    d = min(d, 4.0 - d);
    return 1.0 - smoothstep(0.3, 0.7, d);
}

// The ring's colour at a point `turn` of the way round it.
vec3 ringColour(float turn) {
    float q = fract(turn - uFanTurn) * 4.0;
    return uFanA * quarter(q, 0.5) + uFanB * quarter(q, 1.5)
        + uFanC * quarter(q, 2.5) + uFanD * quarter(q, 3.5);
}

// And how brightly it is lit there.
float ringLevel(float turn) {
    float wave = 0.5 + 0.5 * cos(TAU * (turn - uFanTurn));
    return uFanLevel * mix(1.0, 0.1 + 0.9 * wave * wave, uFanComet);
}

// What the screen shows: the picture, filling it, with what does not fit cut off evenly from both
// sides or from top and bottom.
vec3 wallpaper(vec2 uv) {
    vec2 size = vec2(textureSize(uScreen, 0));
    float shape = size.x / size.y;
    vec2 keep = shape > SCREEN_SHAPE ? vec2(SCREEN_SHAPE / shape, 1.0) : vec2(1.0, shape / SCREEN_SHAPE);
    // A picture's first row is its top, and uv runs up the screen from the bottom.
    vec3 c = texture(uScreen, (vec2(uv.x, 1.0 - uv.y) - 0.5) * keep + 0.5).rgb;
    return pow(c, vec3(2.2));
}

void main() {
    // Light thrown on the glass round a lit zone. Its colour is laid over what is under it.
    if (uKind == GLOW_FAN) {
        float fall = vUv.y * vUv.y * vUv.y;
        float a = ringLevel(vUv.x) * fall * 0.55;
        fragColor = vec4(encode(ringColour(vUv.x) * 1.3) * a, a);
        return;
    }
    if (uKind == GLOW_LOGO) {
        float fall = max(1.0 - length((vUv - 0.5) * 2.0), 0.0);
        float a = uLogoLevel * fall * fall * 0.45;
        fragColor = vec4(encode(uLogoColor * 1.3) * a, a);
        return;
    }
    if (uKind == GLOW_TRIGGER) {
        // vUv is how far this is from the lit channel, 1 being as far as its light reaches.
        float fall = max(1.0 - length(vUv), 0.0);
        float a = uTriggerLevel * fall * fall * 0.5;
        fragColor = vec4(encode(uTriggerColor * 1.3) * a, a);
        return;
    }

    vec3 n = normalize(vNormal);
    vec3 v = normalize(uEye - vWorld);
    float nv = clamp(dot(n, v), 0.0, 1.0);
    vec3 base = uBase.rgb;

    vec3 f0 = mix(vec3(0.04), base, uMetal);
    vec3 fresnel = f0 + (max(vec3(1.0 - uRough), f0) - f0) * pow(1.0 - nv, 5.0);
    vec3 shine = studio(reflect(-v, n), uRough) * fresnel;
    vec3 col = base * (1.0 - uMetal) * irradiance(n) + shine;

    if (uKind == GLASS) {
        // Clear: only what it reflects is added to what is behind it.
        fragColor = vec4(min(shine * 1.6, vec3(1.0)), uBase.a);
        return;
    }

    if (uKind == LED_FAN) {
        float lit = ringLevel(vUv.x);
        float across = 1.0 - abs(vUv.y * 2.0 - 1.0);
        vec3 glow = ringColour(vUv.x) * (0.9 + 0.7 * smoothstep(0.0, 0.8, across));
        col = col * (1.0 - 0.8 * lit) + glow * lit;
    } else if (uKind == LED_LOGO) {
        col = mix(col, uLogoColor * 1.5 + vec3(0.12), uLogoLevel);
    } else if (uKind == LED_TRIGGER) {
        col = mix(col, uTriggerColor * 1.5 + vec3(0.12), uTriggerLevel);
    } else if (uKind == FAN_CAVITY || uKind == FAN_BLUR) {
        // Inside the fan's well: the studio reaches less of it the deeper it goes, and the ring lights it.
        vec2 away = vBody.xy - uFanCentre.xy;
        float turn = uKind == FAN_BLUR ? vUv.x : atan(away.y, away.x + 0.0001) / TAU;
        float depth = clamp((vBody.z - uFanCentre.z) / 2.2, 0.0, 1.0);
        col *= mix(1.0, 0.4, depth);
        col += (base * 2.0 + 0.015) * ringColour(turn) * ringLevel(turn);
        if (uKind == FAN_BLUR) {
            float streaks = 0.5 + 0.5 * sin(TAU * (vUv.x * 3.0 - uBlurTurn));
            float a = uBlur * (0.62 + 0.38 * streaks);
            fragColor = vec4(encode(col) * a, a);
            return;
        }
    } else if (uKind == DISPLAY) {
        col = wallpaper(vUv) + shine;
    }

    fragColor = vec4(encode(col), 1.0);
}
