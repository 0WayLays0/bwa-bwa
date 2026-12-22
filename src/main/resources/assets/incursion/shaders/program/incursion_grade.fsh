#version 150

// The incursion's film grade (arcanes_oublies): while another world comes down the sky, the picture is graded like a
// film. A filmic curve (deeper blacks lifted a hair, highlights rolled off), the colour washed out, cold teal in the
// shadows and warm light in the highlights, everything leaning towards the incursion's own colour (Tint); the bright
// parts bloom; at the edges the colours split (chromatic fringes, stronger when the ground shakes); a vignette; a fine
// moving grain; Flash burns the picture to white at the impact; Blur (waking up after it) softens it all. Amount
// mixes it with the picture as it was.
// Written by tools/incursion_assets.py.

uniform sampler2D DiffuseSampler;

in vec2 texCoord;
in vec2 oneTexel;

uniform float Amount;
uniform float Time;
uniform float Contrast;
uniform float Saturation;
uniform float Teal;
uniform float Warm;
uniform float TintR;
uniform float TintG;
uniform float TintB;
uniform float Glow;
uniform float Aberration;
uniform float Vignette;
uniform float Grain;
uniform float Exposure;
uniform float Flash;
uniform float Blur;

out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

vec3 filmic(vec3 x) {
    // A filmic curve (after the usual "ACES fitted" shape): soft toe, long shoulder
    x *= 0.8;
    vec3 a = x * (x * 2.51 + 0.03);
    vec3 b = x * (x * 2.43 + 0.59) + 0.14;
    return clamp(a / b, 0.0, 1.0);
}

void main() {
    vec2 centred = texCoord - 0.5;
    float r2 = dot(centred * vec2(1.4, 1.0), centred * vec2(1.4, 1.0));
    // Chromatic fringes: red pulled out, blue pulled in, more towards the edges
    vec2 shift = centred * Aberration * (0.004 + 0.012 * r2);
    vec3 base = texture(DiffuseSampler, texCoord).rgb;
    vec3 c = vec3(texture(DiffuseSampler, texCoord + shift).r, base.g, texture(DiffuseSampler, texCoord - shift).b);
    // Bloom: the bright parts round about, gathered on a ring of taps
    vec3 bloom = vec3(0.0);
    vec3 soft = vec3(0.0);
    float spread = 1.0 + Blur * 2.5;
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 0.5236;
        for (int k = 1; k <= 2; k++) {
            vec2 o = vec2(cos(a), sin(a)) * oneTexel * (6.0 * float(k)) * spread;
            vec3 s = texture(DiffuseSampler, texCoord + o).rgb;
            bloom += max(s - 0.62, 0.0);
            soft += s;
        }
    }
    // Waking up: the picture blurred, coming back sharp
    c = mix(c, (soft + c * 2.0) / 26.0, clamp(Blur, 0.0, 1.0));
    c += bloom / 24.0 * Glow * 2.2;
    c *= Exposure;
    // The grade: washed colour, cold shadows, warm highlights, leaning to the tint
    float l = dot(c, LUMA);
    c = mix(vec3(l), c, Saturation);
    vec3 teal = vec3(0.62, 0.92, 1.05);
    vec3 warm = vec3(1.12, 0.92, 0.72);
    vec3 tint = vec3(TintR, TintG, TintB);
    c *= mix(vec3(1.0), teal, Teal * (1.0 - smoothstep(0.05, 0.55, l)));
    c *= mix(vec3(1.0), warm * tint, Warm * smoothstep(0.25, 0.95, l));
    c = filmic(c * 1.25);
    c = (c - 0.5) * Contrast + 0.5;
    // Vignette, grain
    c *= 1.0 - Vignette * smoothstep(0.12, 0.62, r2);
    float n = hash(texCoord * vec2(1931.0, 1213.0) + fract(Time * 7.31) * 113.0) - 0.5;
    c += n * Grain * (0.6 + 0.4 * (1.0 - l));
    // The impact: burnt to white
    c = mix(c, vec3(1.0, 0.98, 0.94), clamp(Flash, 0.0, 1.0));
    fragColor = vec4(mix(base, clamp(c, 0.0, 1.0), clamp(Amount, 0.0, 1.0)), 1.0);
}
