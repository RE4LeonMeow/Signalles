/* Optional counters, sampled by the replay thread. No guest addresses,
 * uniforms, textures, input or screenshots are recorded. The GPU estimate
 * uses existing queue timestamps, which may lag the current frame. */
static void sg_scene_stats(uint64_t fs,int compute){
    static int enabled=-1;
    if(enabled<0)enabled=getenv("SIGNALLESS_SCENE_STATS")!=NULL;
    if(!enabled)return;
    static uint64_t frame,first;
    static unsigned draws,lights,filters,dispatches,samples,n;
    static double gpu;
    static struct timespec start;
    extern double vk_gpu_ms_recent(void);
    if(!n || frame!=g_tex_frame){
        if(n){
            double ms=vk_gpu_ms_recent();
            if(ms>0){gpu+=ms;samples++;}
        }
        if(!n || n>=30 || g_tex_frame!=frame+1){
            struct timespec now;
            clock_gettime(CLOCK_MONOTONIC,&now);
            double elapsed=(now.tv_sec-start.tv_sec)*1000.0+(now.tv_nsec-start.tv_nsec)/1000000.0;
            if(n==30 && g_tex_frame==frame+1 && elapsed>0 && elapsed<4000)
                VKLOG("[Signalles] scene %llu-%llu, %.2f ms/frame, recent GPU %.2f ms (%u samples), "
                      "%.1f draws, %.1f additive, %.1f filters, %.1f compute per frame",
                      (unsigned long long)first,(unsigned long long)frame,elapsed/n,samples?gpu/samples:-1.0,
                      samples,(double)draws/n,(double)lights/n,(double)filters/n,(double)dispatches/n);
            first=g_tex_frame;start=now;gpu=0;
            draws=lights=filters=dispatches=samples=n=0;
        }
        frame=g_tex_frame;n++;
    }
    if(compute){dispatches++;return;}
    draws++;
    if(S.ncol==1 && S.rt_has_col[0] && vk_fmt(S.rt_col[0].d.format) &&
       vk_fmt(S.rt_col[0].d.format)->vk==VK_FORMAT_R16G16B16A16_UNORM && (S.color.blend_en&1) &&
       S.blend[0].src_rgb==2 && S.blend[0].dst_rgb==2 && S.blend[0].eq_rgb==1)lights++;
    if(fs==0xd1eb2f38093c0dbfull || fs==0x15d21f52ca8826ffull)filters++;
}
