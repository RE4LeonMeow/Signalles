"""Scale first-use scene attachments only. Keep the 1080p backing image and NVN layout logical."""
def patch(name,data,change):
    if name=='dm/android/gfx_vk_tex.c':
        data=change(data,'static vkimg_t *img_new(const tex_t *t, const vkfmt_t *f) {','''static vkimg_t *img_create(const tex_t *,const vkfmt_t *,int);
static vkimg_t *img_new(const tex_t *t,const vkfmt_t *f){ return img_create(t,f,0); }
static vkimg_t *img_create(const tex_t *t, const vkfmt_t *f, int attachment) {''')
        anchor='im->fmt = f->vk; im->vtype = vtype_of(d->target); im->aspect = aspect_of(f);'
        data=change(data,anchor,anchor+'''
    // Never resize an uploaded texture, storage image, array, compressed surface or mip chain.
    if(attachment && d->samples<=1 && im->levels==1 && im->layers==1 && im->d==1 &&
       im->vtype==VK_IMAGE_VIEW_TYPE_2D && !f->compressed && !f->dec &&
       !(d->flags & (NVN_TEXTURE_FLAGS_IMAGE|NVN_TEXTURE_FLAGS_LINEAR|NVN_TEXTURE_FLAGS_LINEAR_RENDER_TARGET)) &&
       (im->w==1280 && im->h==720)){
        const char *opt=getenv("SIGNALLESS_HEIGHT");
        unsigned goal=opt ? atoi(opt) : 720;
        if(goal==540 || goal==450 || goal==360){
            static int logged;
            if(logged++<10) VKLOG("[Signalles] scene target %ux%u -> %ux%u fmt %d",im->w,im->h,im->w*goal/720,im->h*goal/720,im->fmt);
            im->w=im->w*goal/720; im->h=im->h*goal/720;
        }
    }''')
        assert data.count(b'vk_tex_(const tex_t *t)')==2
        data=data.replace(b'vk_tex_(const tex_t *t)',b'vk_tex_(const tex_t *t, int attachment)')
        data=change(data,'vk_tex_(t);','vk_tex_(t,0);')
        data=change(data,'im = img_new(t, vk_fmt(k.d.format));','im = img_create(t, vk_fmt(k.d.format),attachment);')
        data=change(data,'vkimg_t *im = vk_tex(t); if (img_out)','vkimg_t *im = as_attachment ? vk_tex_(t,1) : vk_tex(t); if (img_out)')
        # The game resolves into a normal image afterwards, so one sample only costs smooth edges.
        anchor='im->samples = d->samples > 1 ? d->samples : 1;'
        data=change(data,anchor,anchor+'''
    if(im->samples>1){
        static int single=-1;
        if(single<0){
            const char *e=getenv("SIGNALLESS_MSAA");
            single=e && !atoi(e);
            VKLOG("[Signalles] MSAA %s, first target %ux%u with %u samples",single?"off":"on",im->w,im->h,im->samples);
        }
        if(single)im->samples=1;
    }''')
        # Only the host render target changes. Keep the guest storage keys,
        # dimensions and byte offsets intact for later texture lookups.
        anchor='static vkimg_t *img_create(const tex_t *t, const vkfmt_t *f, int attachment) {'
        data=change(data,anchor,'''static int packaged_tex(const tex_t *);
static int cpu_content_tex(const tex_t *,const vkfmt_t *);
int nvn_ft_written(const tex_t *);
'''+anchor)
        anchor='im->fmt = f->vk; im->vtype = vtype_of(d->target); im->aspect = aspect_of(f);'
        data=change(data,anchor,'''vkfmt_t compact;
    if(attachment && f->vk==VK_FORMAT_R16G16B16A16_UNORM && im->w==320 && im->h==180 &&
       d->target==NVN_TEXTURE_TARGET_2D && im->samples==1 && im->d==1 &&
       im->layers==1 && im->levels==1 && !t->has_layout && t->pool &&
       !(d->flags & (NVN_TEXTURE_FLAGS_IMAGE|NVN_TEXTURE_FLAGS_LINEAR|NVN_TEXTURE_FLAGS_SPARSE|
                     NVN_TEXTURE_FLAGS_LINEAR_RENDER_TARGET|NVN_TEXTURE_FLAGS_DISPLAY))){
        const char *bits=getenv("SIGNALLESS_LIGHT_BITS");
        if(bits && !strcmp(bits,"8") && !packaged_tex(t) &&
           (!t->mem || (!nvn_ft_written(t) && !cpu_content_tex(t,f)))){
            VkFormatProperties props;
            vkGetPhysicalDeviceFormatProperties(V.pd,VK_FORMAT_R8G8B8A8_UNORM,&props);
            VkFormatFeatureFlags needed=VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT|
                VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT|VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT|
                VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT|VK_FORMAT_FEATURE_TRANSFER_SRC_BIT|
                VK_FORMAT_FEATURE_TRANSFER_DST_BIT;
            if((props.optimalTilingFeatures&needed)==needed){
                compact=*f;compact.vk=VK_FORMAT_R8G8B8A8_UNORM;compact.bpb=4;f=&compact;
            }
        }
    }
    if(attachment && f->vk==VK_FORMAT_D16_UNORM && im->w==im->h &&
       (im->w==128 || im->w==256) && im->d==1 && im->samples==1 && im->levels==1 &&
       (im->layers==1 || im->layers==6) && !t->has_layout && t->pool &&
       !(d->flags & (NVN_TEXTURE_FLAGS_IMAGE|NVN_TEXTURE_FLAGS_LINEAR|NVN_TEXTURE_FLAGS_SPARSE|
                     NVN_TEXTURE_FLAGS_LINEAR_RENDER_TARGET|NVN_TEXTURE_FLAGS_DISPLAY))){
        const char *opt=getenv("SIGNALLESS_SHADOW_PERCENT");
        unsigned pct=opt?atoi(opt):100;
        if((pct==75 || pct==50) && !packaged_tex(t) &&
           (!t->mem || (!nvn_ft_written(t) && !cpu_content_tex(t,f)))){
            unsigned size=im->w*pct/100;
            static int reported;
            if(reported++<6)VKLOG("[Signalles] D16 shadow map %u -> %u, %u layers",im->w,size,im->layers);
            im->w=im->h=size;
        }
    }
    '''+anchor)
        anchor='VkResult r = vkCreateImage(V.dev, &ci, NULL, &im->img);'
        data=change(data,anchor,anchor+'''
    if(f==&compact){
        if(r){
            VKLOG("[Signalles] 8-bit lighting target refused (%d), retrying original",r);
            free(im);return img_create(t,vk_fmt(d->format),0);
        }
        static int logged;
        if(logged++<4)VKLOG("[Signalles] lighting target %ux%u RGBA8, original RGBA16",im->w,im->h);
    }''')
        anchor='VkFormat fmt = f->vk;'
        data=change(data,anchor,anchor+'''
    // Both sampling and render passes must use the physical image format.
    if(im->fmt==VK_FORMAT_R8G8B8A8_UNORM && fmt==VK_FORMAT_R16G16B16A16_UNORM &&
       im->w==320 && im->h==180 && vk_fmt(im->nvn_format)->vk==VK_FORMAT_R16G16B16A16_UNORM)
        fmt=im->fmt;''')
    if name=='dm/android/gfx_vk_exec_passes.inc':
        data=b'static float scene_factor=1.f;\n'+data
        # SIGNALIS runs handheld, upper-left origin, crop (0,0,1280,720).
        # Restrict tile load/store and clear rectangles on DISPLAY passes.
        anchor='P_ri = (VkRenderingInfo){VK_STRUCTURE_TYPE_RENDERING_INFO, NULL, 0, {{0, 0}, {w, h}}, layers, 0, (uint32_t)ncol, P_ca,'
        data=change(data,anchor,'''if(!g_lower_left && w==1920 && h==1080 && ncol==1 && ca[0].imageView &&
        (S.rt_col[0].d.flags & NVN_TEXTURE_FLAGS_DISPLAY) &&
        S.vp[0][0]==0 && S.vp[0][1]==0 && S.vp[0][2]==1280 && S.vp[0][3]==720){
        static int trim=-1;
        if(trim<0){
            const char *e=getenv("SIGNALLESS_TRIM");
            trim=!e || atoi(e);
            VKLOG("[Signalles] handheld display render area %s",trim?"1280x720":"1920x1080");
        }
        if(trim){w=1280;h=720;}
    }
    '''+anchor)
        anchor='S.pass_open = 2; S.pass_w = w;'
        data=change(data,anchor,'''scene_factor=1.f;
    if(!g_gs_fx_pass) for(int i=0;i<=8;i++){
        if(i==8 ? !da.imageView : i>=ncol || !ca[i].imageView)continue;
        vkimg_t *a=P_att[i].im;
        const tex_t *t=i==8?&S.rt_dep:&S.rt_col[i];
        if(a && a->w==w && a->h==h && t->d.width>w && a->levels==1 &&
           ((t->d.width==1280 && t->d.height==720) ||
            (i==8 && a->fmt==VK_FORMAT_D16_UNORM && t->d.width==t->d.height &&
             (t->d.width==128 || t->d.width==256)))){
            scene_factor=(float)w/t->d.width;
            break;
        }
    }
    '''+anchor)
        anchor='int64_t sx = S.sc.x, sy = S.sc.y, sx1 = (int64_t)S.sc.x + S.sc.w, sy1 = (int64_t)S.sc.y + S.sc.h;'
        data=change(data,anchor,anchor+'''
        if(scene_factor<1.f){
            sx=llround(sx*scene_factor); sy=llround(sy*scene_factor);
            sx1=llround(sx1*scene_factor); sy1=llround(sy1*scene_factor);
        }''')
    if name=='dm/android/gfx_vk_exec_draws.inc':
        anchor='VkViewport vp = {x, y, w, h, S.dnear, S.dfar};'
        data=change(data,anchor,'''else if(scene_factor<1.f){x*=scene_factor; y*=scene_factor; w*=scene_factor; h*=scene_factor;}
    '''+anchor)
    if name=='dm/android/gfx_vk_exec_copies.inc':
        # Vulkan can only resolve a multisampled image. With MSAA off this is a plain copy.
        anchor='if (!s || !d) return;\n    const vkfmt_t *sf = vk_fmt(c->src->d.format), *df = vk_fmt(c->dst->d.format);'
        data=change(data,anchor,'''if (!s || !d) return;
    p_copy_t2t plain;
    if((c->flags & DM_COPY_RESOLVE) && s->samples<=1){plain=*c;plain.flags&=~DM_COPY_RESOLVE;c=&plain;}
    const vkfmt_t *sf = vk_fmt(c->src->d.format), *df = vk_fmt(c->dst->d.format);''')
        anchor='p_copy_t2t k = *c; c = &k; d->gpu_w = 1;'
        data=change(data,anchor,anchor+'''
        // Source and destination can have different physical extents. Map
        // endpoints independently before the normal bounds/blit checks.
        '''+''.join('''
        if(%s->levels==1 && %s->w<%s->d.width && %s->h<%s->d.height){
            double f=(double)%s->w/%s->d.width;
            int x=lround(k.%s.xoffset*f), y=lround(k.%s.yoffset*f);
            k.%s.width=lround(((double)k.%s.xoffset+k.%s.width)*f)-x;
            k.%s.height=lround(((double)k.%s.yoffset+k.%s.height)*f)-y;
            k.%s.xoffset=x; k.%s.yoffset=y;
        }'''%(im,im,t,im,t,im,t,*([r]*10)) for im,t,r in [('s','k.src','sr'),('d','k.dst','dr')]))
        anchor='if (!im || !f) return;'
        data=change(data,anchor,anchor+'''
    if(im->levels==1 && im->w<c->tex->d.width && im->h<c->tex->d.height &&
       (c->r.xoffset<0 || c->r.yoffset<0 || (int64_t)c->r.xoffset+c->r.width>im->w || (int64_t)c->r.yoffset+c->r.height>im->h)){
        VKRED_ONCE(72,"scaled target CPU transfer out of range");return;
    }''')
    return data
