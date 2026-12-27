"""Mali pass scheduling for the handheld renderer."""
from pathlib import Path
def patch(name,data,change):
    if name=='dm/android/gfx_vk_present.c':
        data=change(data,'base = (int)fmaxf(2, roundf(h * 0.022f / PF_CAP))',
                         'base = (int)fmaxf(1, roundf(h * 0.022f / PF_CAP))')
    if name=='dm/android/gfx_vk_exec_passes.inc':
        data=change(data,'static int pass_commit(void) {','static int sg_no_depth;\n'+Path(__file__).with_name('passes.c').read_text()+'static int pass_commit(void) {')
        data=change(data,'S.pass_open = 0; g_pruned_color = 0;', 'S.pass_open = 0; sg_no_depth = 0; sg_detach_key = 0; g_pruned_color = 0;')
        anchor='static void clear_ds(const p_clear_ds *c) {'
        data=change(data,anchor,anchor+'\n    if(sg_no_depth){sg_depth_needed();vk_end_pass();}')
        data=change(data,'static int pass_commit(void) {','''// Tiled GPUs can prepare the next pass's vertices while the previous
// fragment work finishes. Limit this to simple uniform-only vertex programs.
// A later draw with other resources first transitions to a full dependency.
static int sg_parallel_pass;
static int sg_uniform_vertices(void){
    if(!S.sh[0] || S.sh[2] || S.rast_discard || g_gs_fx_pass)return 0;
    for(int i=0;i<S.sh[0]->nbind;i++)
        if(S.sh[0]->b[i].desc!=RD_UBO &&
           !(S.sh[0]->b[i].desc==RD_SSBO && (sg_pass_flags()&4) && !sg_fragment_writes))return 0;
    return 1;
}
static void sg_draw_dependency(VkCommandBuffer cb,int can_overlap){
    static int enabled=-1;
    if(enabled<0){
        const char *opt=getenv("SIGNALLESS_OVERLAP");
        enabled=V.props.vendorID==0x13b5 && opt && atoi(opt);
    }
    // Data written by a fragment shader or transform feedback keeps the full wait.
    sg_parallel_pass=(enabled || (sg_pass_flags()&4)) && can_overlap && !sg_fragment_writes && !sg_feedback_used && sg_uniform_vertices();
    if(can_overlap && !sg_parallel_pass && (sg_pass_flags()&4) && S.sh[0]){
        static uint64_t seen[8];static int n;int k=0;
        while(k<n && seen[k]!=S.sh[0]->key)k++;
        if(k==n && n<8){
            seen[n++]=S.sh[0]->key;
            char t[200];int o=0;t[0]=0;
            for(int i=0;i<S.sh[0]->nbind && o<180;i++)o+=snprintf(t+o,sizeof t-(size_t)o," %d",S.sh[0]->b[i].desc);
            VKLOG("[Signalles] full wait: vertex shader %016llx, geometry %d, feedback %d, bindings%s",
                  (unsigned long long)S.sh[0]->key,S.sh[2]!=NULL,sg_feedback_used,t);
        }
    }
    sg_waits[sg_parallel_pass?0:can_overlap?3:!S.ncol?1:4]++;
    if(!sg_parallel_pass){ vk_img_barrier_all(cb); return; }
    static int first=1;
    if(first){first=0;VKLOG("[Signalles] Mali pass overlap enabled");}
    VkMemoryBarrier mem={VK_STRUCTURE_TYPE_MEMORY_BARRIER,NULL,
        VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT,
        VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT};
    VkPipelineStageFlags pre=VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT|
        VK_PIPELINE_STAGE_VERTEX_INPUT_BIT|VK_PIPELINE_STAGE_VERTEX_SHADER_BIT;
    VkPipelineStageFlags pixel=VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT|VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT|
        VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT|VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    // Keep transfer, compute and host visibility for vertex/index buffers and uniforms.
    vkCmdPipelineBarrier(cb,pre|VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT|VK_PIPELINE_STAGE_TRANSFER_BIT|
        VK_PIPELINE_STAGE_HOST_BIT,pre,0,1,&mem,0,NULL,0,NULL);
    // Attachment writes must still be visible to texture reads, blending and depth/stencil.
    vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,pixel,0,1,&mem,0,NULL,0,NULL);
}
static int pass_commit(void) {''')
        data=change(data,'if (!g_x_nobar) vk_img_barrier_all(cb);',
                    '''if (!g_x_nobar){
        // The colour slots may be bound but empty while only depth is drawn.
        int colours=0;for(int i=0;i<ncol;i++)colours+=ca[i].imageView!=VK_NULL_HANDLE;
        sg_draw_dependency(cb, !g_pass_wmem && !cut_touch && samples==1 && !g_lrz_touch &&
                           (ncol==1 || (colours<=1 && (sg_pass_flags()&8))));
    }''')
    if name=='dm/android/gfx_vk_exec_draws.inc':
        data=Path(__file__).with_name('tiles.c').read_bytes()+b'\n'+Path(__file__).with_name('depthless.c').read_bytes()+b'\nstatic uint64_t sg_last_fragment;\n'+data
        data=Path(__file__).with_name('scene_stats.c').read_bytes()+b'\n'+data
        data=change(data,'g_vkst.draws++; if (++g_pass_draws',
                    'sg_last_fragment = k.raster_discard ? 0 : k.key[1];\n    sg_scene_stats(sg_last_fragment,0);\n    g_vkst.draws++; if (++g_pass_draws')
        data=change(data,'k.alt = (uint32_t)g_spv_alt;', '''k.alt = (uint32_t)g_spv_alt;
    // Alternate in a single camera position without changing the saved
    // mode. k.alt uses a distinct pipeline key and is never recorded.
    if(!k.alt && V.props.vendorID==0x13b5 && (k.key[1]==0xd1eb2f38093c0dbfull ||
       k.key[1]==0x15d21f52ca8826ffull) && getenv("SIGNALLESS_AB_FIR") && getenv("SIGNALLESS_FILTER")){
        static int prev=-1;
        k.alt=((g_tex_frame/600)&1)?2:0;
        if(prev!=(int)k.alt){
            VKLOG("[Signalles] frame %llu FIR comparison %s",(unsigned long long)g_tex_frame,k.alt?"vector":"baseline");
            prev=(int)k.alt;
        }
    }''')
        data=change(data,'    prune_masked_color();','    prune_masked_color();\n    sg_tiles();\n    sg_depthless();')
        anchor='if (S.ms.a2c) pruned_color_end(&g_prune_split_a2c);'
        data=change(data,anchor+'''
    if (!begin_pass())''',anchor+'''
    if(sg_no_depth && (S.ds.dt || S.ds.st)){sg_depth_needed();vk_end_pass();}
    if(S.pass_open && sg_parallel_pass && !sg_uniform_vertices()){
        if(S.pass_open==1)vk_end_pass();
        else {vk_img_barrier_all(vk_cmd());sg_parallel_pass=0;}
    }
    if (!begin_pass())''')
        anchor='g_pass_wmem |= shader_wmem(S.sh[0]) | shader_wmem(k.raster_discard ? NULL : S.sh[1]) | shader_wmem(S.sh[2]);'
        data=change(data,anchor,'''if(!sg_fragment_writes && !k.raster_discard && shader_wmem(S.sh[1])){
        sg_fragment_writes=1;
        VKLOG("[Signalles] fragment shader %016llx writes memory, full waits kept",(unsigned long long)k.key[1]);
    }
    '''+anchor)
    if name=='dm/android/gfx_vk_exec_walker.inc':
        data=change(data,'tf_state((const p_tf_state *)a); break;','sg_feedback_used=1; tf_state((const p_tf_state *)a); break;')
        anchor='if (S.pass_open == 2 && !(bits & ~0x7)) break;'
        data=change(data,anchor,anchor+'\n            if(sg_barrier(bits))break;')
        data=change(data,'case OP_DISPATCH: dispatch((const p_dispatch *)a);',
                    'case OP_DISPATCH: sg_scene_stats(0,1); dispatch((const p_dispatch *)a);')
        anchor='if (g_order_keep && !g_gs_qn && S.pass_open == 1 && !(bits & ~0x7)) { g_order_pending = 1; break; }'
        data=change(data,anchor,'''// SIGNALIS updates a uniform between sprites. The new contents are in
            // the next draw's uniform shadow. Invalidating only the shader cache
            // need not store and reload every colour and depth tile. Reuse the
            // draw-time checks for storage writes and attachment feedback.
            if(bits==NVN_BARRIER_INVALIDATE_SHADER_BIT && !g_gs_qn &&
               S.pass_open==1 && !g_pass_wmem && V.props.vendorID==0x13b5){
                static int batch=-1;
                if(batch<0){
                    const char *opt=getenv("SIGNALLESS_SPRITES");
                    batch=opt && atoi(opt);
                }
                if(batch){
                    static int noticed;
                    if(!noticed){noticed=1;VKLOG("[Signalles] checking sprite uniform barriers at next draw");}
                    g_order_pending=1;break;
                }
            }
            // Opt-in room experiment. The Unity opaque pass has already
            // synchronized textures from earlier passes. Only defer its
            // 0x13 barrier when storage writes are absent. The draw-time
            // feedback check still splits before any attachment sample.
            if(bits==(NVN_BARRIER_INVALIDATE_TEXTURE_BIT|3) &&
               V.props.vendorID==0x13b5 && S.pass_open==1 && g_pass_draws &&
               S.pass_w==640 && S.pass_h==360 &&
               getenv("SIGNALLESS_SPRITES") && getenv("SIGNALLESS_AB_LIGHTING")){
                static int prior=-1,details;
                int safe=!g_gs_qn && !g_pass_wmem && S.ncol==1 && S.samples==1 &&
                    S.cfmt[0]==VK_FORMAT_R16G16B16A16_UNORM && S.dfmt==VK_FORMAT_D24_UNORM_S8_UINT &&
                    (sg_last_fragment==0x38ec50b51be9baffull || sg_last_fragment==0xf13a9249a8ee88b3ull);
                if(details<5){
                    VKLOG("[Signalles] barrier 13, previous fragment %016llx, formats %u/%u, eligible %d",
                          (unsigned long long)sg_last_fragment,S.cfmt[0],S.dfmt,safe);
                    details++;
                }
                if(safe){
                    int merge=(g_tex_frame/600)&1;
                    if(merge!=prior){
                        VKLOG("[Signalles] frame %llu lighting comparison %s",(unsigned long long)g_tex_frame,
                              merge?"deferred":"baseline");
                        prior=merge;
                    }
                    if(merge){g_order_pending=1;break;}
                }
            }
            '''+anchor)
    if name=='dm/android/gfx_vk_shader.c':
        data=Path(__file__).with_name('color_filter.c').read_bytes()+b'\n'+data
        data=Path(__file__).with_name('fir.c').read_bytes()+b'\n'+data
        data=Path(__file__).with_name('scene_filter.c').read_bytes()+b'\n'+data
        anchor='VkResult vr = vkCreateShaderModule(V.dev, &ci, NULL, &s->mod); s->spv = w; s->nspv = nw;'
        data=change(data,anchor,'''VkResult vr=VK_ERROR_INITIALIZATION_FAILED;
    if(stage==1 && V.props.vendorID==0x13b5 && s->c1_len==256 &&
       (key==0xd1eb2f38093c0dbfull || key==0x15d21f52ca8826ffull) &&
       nw>=8300 && nw<=8426 && getenv("SIGNALLESS_FILTER")){
        uint32_t *fast=malloc((nw+1200)*sizeof(*fast));
        unsigned len=fast?sg_color_filter(w,nw,s->c1,fast):0;
        // Use the measured vector path during prewarm as well as gameplay.
        // Keep the baseline as fallback and for same-session comparisons.
        if(len && !getenv("SIGNALLESS_AB_FIR") && !getenv("SIGNALLESS_NO_FIR")){
            uint32_t *fir=malloc((len+1600)*sizeof(*fir));
            unsigned flen=fir?sg_fir(fast,len,s->c1,fir):0;
            if(flen){
                VkShaderModuleCreateInfo alt=ci;alt.pCode=fir;alt.codeSize=(size_t)flen*4;
                vr=vkCreateShaderModule(V.dev,&alt,NULL,&s->mod);
                if(!vr){
                    free(w);w=fir;fir=NULL;nw=flen;
                    VKLOG("[Signalles] 22-tap colour filter %016llx, two RGB accumulators (%u words)",
                          (unsigned long long)key,flen);
                }
            }
            free(fir);
        }
        if(!len)VKLOG("[Signalles] original colour filter retained (%u words)",nw);
        if(vr && len){
            VkShaderModuleCreateInfo alt=ci;alt.pCode=fast;alt.codeSize=(size_t)len*4;
            vr=vkCreateShaderModule(V.dev,&alt,NULL,&s->mod);
            if(!vr){
                free(w);w=fast;fast=NULL;nw=len;
                VKLOG("[Signalles] 22-tap colour filter %016llx, constant coefficients",(unsigned long long)key);
            }
        }
        free(fast);
    }
    if(stage==1 && V.props.vendorID==0x13b5 && s->c1_len==256 &&
       sg_scene_size(key) && nw<=16000 && getenv("SIGNALLESS_FILTER") && !getenv("SIGNALLESS_NO_SCENE")){
        for(int i=0;i<s->nbind;i++)if(s->b[i].kind==RK_C1){
            uint32_t *fast=malloc(4*nw*sizeof(*fast));
            unsigned len=fast?sg_scene_filter(key,w,nw,s->c1,s->b[i].binding,fast):0;
            if(len){
                VkShaderModuleCreateInfo alt=ci;alt.pCode=fast;alt.codeSize=(size_t)len*4;
                vr=vkCreateShaderModule(V.dev,&alt,NULL,&s->mod);
                if(!vr){
                    free(w);w=fast;fast=NULL;nw=len;
                    VKLOG("[Signalles] scene shader %016llx, %u words",(unsigned long long)key,len);
                }
            }
            free(fast);
            break;
        }
    }
    if(vr)vr=vkCreateShaderModule(V.dev,&ci,NULL,&s->mod);
    s->spv=w;s->nspv=nw;''')
        anchor='static VkShaderModule alt_module(vkshader_t *s) {'
        data=change(data,anchor,anchor+'''
    if(getenv("SIGNALLESS_AB_FIR") && getenv("SIGNALLESS_FILTER") && V.props.vendorID==0x13b5 &&
       (s->key==0xd1eb2f38093c0dbfull || s->key==0x15d21f52ca8826ffull) &&
       s->spv && s->c1_len==256 && s->nspv>=7900 && s->nspv<=8200){
        uint32_t *fir=malloc((s->nspv+1600)*sizeof(*fir));
        unsigned len=fir?sg_fir(s->spv,s->nspv,s->c1,fir):0;
        VkShaderModule mod=s->mod;
        if(len){
            VkShaderModuleCreateInfo ci={VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,NULL,0,(size_t)len*4,fir};
            if(vkCreateShaderModule(V.dev,&ci,NULL,&mod))mod=s->mod;
            else VKLOG("[Signalles] two RGB accumulators %016llx, %u words",(unsigned long long)s->key,len);
        }
        free(fir);
        return mod;
    }''')
        anchor='static void bundle_auto(void) { static pthread_once_t once = PTHREAD_ONCE_INIT; pthread_once(&once, bundle_open_once); }'
        data=change(data,anchor,anchor+'''
// Hint only the shader pages referenced by recorded pipelines. Their offsets
// were checked when opening the bundle. Android may reclaim these pages.
void sg_prefetch_shaders(const uint64_t *keys,size_t count){
    bundle_auto();
    if(!g_bundle || !count)return;
    const size_t page=(size_t)sysconf(_SC_PAGESIZE);
    if(!page || page>65536)return;
    size_t budget=(getenv("MIKUX_LOW_MEMORY")?8u:64u)<<20,bytes=0,hits=0;
    for(uint32_t i=0;i<g_nent && bytes<budget;i++){
        const bent *t=g_ent+i;
        size_t l=0,r=count;
        while(l<r){size_t m=l+(r-l)/2;if(keys[m]<t->key)l=m+1;else r=m;}
        if(l==count || keys[l]!=t->key)continue;
        size_t off=t->spv_off/page*page;
        size_t end=(size_t)t->spv_off+t->spv_len;
        if(t->refl_off==end)end+=t->refl_len;
        size_t len=(end-off+page-1)/page*page;
        if(len && len<=budget-bytes && madvise((void*)(g_bundle+off),len,MADV_WILLNEED)==0){
            bytes+=len;hits++;
        }
    }
    VKLOG("[Signalles] shader read-ahead: %zu entries, %zu KiB requested",hits,bytes>>10);
}''')
    if name=='dm/android/gfx_vk_exec_pipelines.inc':
        data=change(data,'k->alt && !k->um[i] && !k->im[i] && !xo[i] ? 1u << 31 : xo[i]',
                    '(k->alt==2 ? (i==1 && !k->atest && !k->fdz && !k->dual) : k->alt) && !k->um[i] && !k->im[i] && !xo[i] ? 1u << 31 : xo[i]')
        data=change(data,'static void prewarm_start(void) {','''static int sg_key_cmp(const void *p,const void *q){
    uint64_t a=*(const uint64_t*)p,b=*(const uint64_t*)q;
    return (a>b)-(a<b);
}
static void prewarm_start(void) {''')
        anchor='g_pw_left = g_pw_n; g_pw_t0 = tick();'
        data=change(data,anchor,'''if(g_pw_n && g_pw_n<=65536){
        uint64_t *keys=malloc(g_pw_n*3*sizeof(*keys));
        if(keys){
            size_t count=0;
            for(size_t i=0;i<g_pw_n;i++)for(int j=0;j<3;j++)
                if(g_pw[i].key[j])keys[count++]=g_pw[i].key[j];
            qsort(keys,count,sizeof(*keys),sg_key_cmp);
            extern void sg_prefetch_shaders(const uint64_t*,size_t);
            sg_prefetch_shaders(keys,count);
            free(keys);
        }
    }
    '''+anchor)
    return data
