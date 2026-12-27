#ifndef HALO_GROOVE_GLSL
#define HALO_GROOVE_GLSL

// Where one block ends and the next begins: a fine groove with worn edges, that far away melts into the wall.
// p is a place among the blocks, n the face it lies on; bends the normal and returns how much light the groove lets out.
float groove(vec3 p, vec3 n, inout vec3 normal) {
    const float WIDE = 0.022;
    vec3 f = fract(p);
    vec3 off = min(f, 1.0 - f);
    vec3 grain = fwidth(p) + 1e-5;
    // Only lines that lie in the face; a face on a line of its own is no groove.
    vec3 along = clamp((vec3(0.92) - abs(n)) * 8.0, 0.0, 1.0);
    vec3 near = along * (1.0 - smoothstep(vec3(0.0), WIDE + grain, off)) * clamp(WIDE * 1.6 / grain, 0.0, 1.0);
    vec3 lean = mix(vec3(-1.0), vec3(1.0), step(0.5, f)) * near;
    normal = normalize(normal + lean * 0.35);
    return 1.0 - 0.42 * max(near.x, max(near.y, near.z));
}

#endif
