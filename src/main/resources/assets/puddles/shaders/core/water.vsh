#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 3) in ivec2 UV2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec2 texCoord0;
layout(location = 3) out vec4 vertexColor;
layout(location = 4) out vec3 relPos;
layout(location = 9) flat out vec2 features;   // x: night light streaks on, y: splash marks on
layout(location = 8) out vec2 localPos;          // -1..1 across the quad, 0 in the middle
layout(location = 7) flat out float deepness;   // 0..1 how deep this water is
layout(location = 6) flat out float rainAmount; // 0..1 rain falling on this water
layout(location = 5) flat out vec3 puddleInfo; // x: seed 0..1, y: 1 for wall bands / corners, z: footstep strength

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = UV0;
    vertexColor = Color;
    relPos = Position;
    puddleInfo = vec3(float(UV2.x) / 255.0, float(UV2.y & 1), float((UV2.y >> 1) & 15) / 15.0);
    rainAmount = float((UV2.y >> 5) & 15) / 15.0;
    deepness = float((UV2.y >> 9) & 7) / 7.0;
    features = vec2(float((UV2.y >> 14) & 1), float((UV2.y >> 15) & 1));
    int corner = (UV2.y >> 12) & 3;
    localPos = corner == 0 ? vec2(1.0, -1.0) : corner == 1 ? vec2(1.0, 1.0) : corner == 2 ? vec2(-1.0, 1.0) : vec2(-1.0, -1.0);
}
