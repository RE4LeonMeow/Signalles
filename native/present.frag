#version 450
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 color;
layout(set=0,binding=0) uniform sampler2D game;
void main(){
    color=textureLod(game,uv,0.0);
}
