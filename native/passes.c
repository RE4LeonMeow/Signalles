/* Render pass work for tiled Mali GPUs. The picture must stay the same.
 * SIGNALLESS_PASSES is a sum: 1 joins passes split only by a barrier that
 * the start of the pass already satisfied, 2 leaves out a depth buffer that
 * the draws do not use, 4 lets vertices of the next pass start early and
 * 8 does that for shadow maps and other passes without a colour target too.
 * SIGNALLESS_PASS_PLAN, for tests in one room, is a row of such sums in hex ("010c"),
 * each used for 600 frames and then the next, over and over. */
static int sg_fragment_writes,sg_feedback_used;
static unsigned sg_bars[8][3];
static unsigned sg_waits[5]; /* early, full: no colour slot, unused, vertex data, other */
static uint64_t sg_split[64];
static uint64_t sg_detach_key;
static int sg_pass_flags(void){
    static int on=-1,steps;
    static char plan[33];
    static uint64_t frame;
    static int now;
    if(on<0){
        const char *a=getenv("SIGNALLESS_PASSES"),*b=getenv("SIGNALLESS_PASS_PLAN");
        int mali=V.props.vendorID==0x13b5;
        on=mali && a?atoi(a)&15:0;
        if(mali && b && strlen(b)<sizeof plan && strspn(b,"0123456789abcdef")==strlen(b))steps=snprintf(plan,sizeof plan,"%s",b);
        now=steps?(int)strtol((char[]){plan[0],0},NULL,16):on;
        VKLOG("[Signalles] pass options %d, plan %s",on,steps?plan:"none");
        if(steps)VKLOG("[Signalles] frame 0 passes comparison set%x",now);
    }
    if(g_tex_frame/600!=frame/600){
        if(steps){
            now=(int)strtol((char[]){plan[g_tex_frame/600%(uint64_t)steps],0},NULL,16);
            VKLOG("[Signalles] frame %llu passes comparison set%x",(unsigned long long)(g_tex_frame/600*600),now);
        }
        char t[256];int o=0;
        for(int i=0;i<8 && sg_bars[i][1];i++)
            o+=snprintf(t+o,sizeof t-(size_t)o," %#x: %u (%u in a pass)",sg_bars[i][0],sg_bars[i][1],sg_bars[i][2]);
        if(o)VKLOG("[Signalles] barriers in 600 frames%s",t);
        memset(sg_bars,0,sizeof sg_bars);
        VKLOG("[Signalles] passes in 600 frames: %u early vertices, full wait %u without colour, %u other targets, %u vertex data, %u other",
              sg_waits[0],sg_waits[1],sg_waits[2],sg_waits[3],sg_waits[4]);
        memset(sg_waits,0,sizeof sg_waits);
    }
    frame=g_tex_frame;
    return now;
}
static void sg_barrier_count(int bits,int open){
    for(int i=0;i<8;i++)if(!sg_bars[i][1] || sg_bars[i][0]==(unsigned)bits){
        sg_bars[i][0]=(unsigned)bits;sg_bars[i][1]++;sg_bars[i][2]+=open==1;return;
    }
}
/* 1: nothing to do now. begin_pass(), copies, clears and dispatches all wait
 * for earlier work themselves. An open pass is checked at its next draw for
 * storage writes and for reading its own targets, and ends there if needed. */
static int sg_barrier(int bits){
    int flags=sg_pass_flags();
    sg_barrier_count(bits,S.pass_open);
    if(!(flags&5) || (bits&~(0x7|NVN_BARRIER_INVALIDATE_TEXTURE_BIT|NVN_BARRIER_INVALIDATE_SHADER_BIT)))return 0;
    if(S.pass_open==0)return (flags&4)!=0;
    if(!(flags&1) || g_gs_qn || g_pass_wmem || S.rast_discard)return 0;
    if(S.pass_open==1)g_order_pending=1;
    return 1;
}
static void sg_depth_needed(void){
    if(sg_detach_key)sg_split[sg_detach_key%64]=sg_detach_key;
    sg_detach_key=0;
}
