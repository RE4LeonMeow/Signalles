#version 450
// Original logical coordinates are shared with input and letterboxing. Rotate positions
// into the swapchain, leaving the sampled picture and overlay texture coordinates intact.
layout(push_constant) uniform Present { vec4 image; vec4 dst; vec4 uv; float flip; float turn; } s;
layout(location = 0) out vec2 uv;
void main(){
    const int indices[6]=int[6](0,1,2,2,1,3);
    int i=indices[gl_VertexIndex];
    vec2 corner=vec2(i&1,i>>1);
    vec2 p=mix(s.dst.xy,s.dst.zw,corner);
    if(s.turn!=0.0)p=vec2(-p.y,p.x)*s.turn;
    gl_Position=vec4(p,0.0,1.0);
    if(s.flip!=0.0)corner.y=1.0-corner.y;
    uv=mix(s.uv.xy,s.uv.zw,corner);
}
