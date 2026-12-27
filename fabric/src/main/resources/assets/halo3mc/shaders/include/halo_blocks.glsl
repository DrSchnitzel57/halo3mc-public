#ifndef HALO_BLOCKS_GLSL
#define HALO_BLOCKS_GLSL

// One section of Halo blocks. Written by BlockLook.
layout(std140) uniform HaloBlocks {
    vec4 Origin;     // from the camera to the section's corner
};

#endif
