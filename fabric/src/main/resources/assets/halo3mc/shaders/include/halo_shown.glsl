#ifndef HALO_SHOWN_GLSL
#define HALO_SHOWN_GLSL

// Halo's own curve: light as it is, rolling off softly until it is all white at one and a half. What shines far brighter
// than that goes white whatever its colour.
vec3 shown(vec3 colour) {
    const float WHITE = 1.4938;
    float over = max(colour.r, max(colour.g, colour.b)) - WHITE;
    colour = clamp(colour, 0.0, WHITE);
    colour *= 1.0041494 - 0.15 * colour * colour;
    colour = mix(colour, vec3(1.0), 0.45 * (1.0 - exp(-max(over, 0.0) * 0.18)));
    return pow(colour, vec3(1.0 / 2.2));
}

#endif
