"""Build-time edits to the verified MikuXAndroid copy, never to the supplied archives."""
from pathlib import Path
src=Path(__file__).parent

def patch(name,data,change):
    if name in ('dm/android/shaders/sr.vert','dm/android/shaders/sr.frag'):
        return (src/('present'+Path(name).suffix)).read_bytes()
    if name=='dm/android/shaders/overlay.vert':
        data=change(data,'vec4 pos; vec4 uv; } q;','vec4 pos; vec4 uv; float alpha; float turn; } q;')
        return change(data,'gl_Position = vec4(mix(q.pos.xy, q.pos.zw, c), 0.0, 1.0);',
            '''vec2 p=mix(q.pos.xy,q.pos.zw,c);
    if(q.turn!=0.0)p=vec2(-p.y,p.x)*q.turn;
    gl_Position=vec4(p,0.0,1.0);''')
    if name!='dm/android/gfx_vk_present.c':return data
    # Android can make more window images than the driver was asked for, up to 64. The stock engine had room for 8:
    # a Helio G100 phone with a 120 Hz screen got more and crashed in the first second, with any driver.
    data=change(data,'static VkImage g_simg[8];','static VkImage g_simg[64];')
    data=change(data,'static VkImageView g_sview[8];','static VkImageView g_sview[64];')
    data=change(data,'VkFramebuffer fb[8]; VkImageView fbview[8]; VkExtent2D fbext[8];','VkFramebuffer fb[64]; VkImageView fbview[64]; VkExtent2D fbext[64];')
    data=change(data,'for (int i = 0; i < 8; i++) { if (g_ov.fb[i])','for (int i = 0; i < 64; i++) { if (g_ov.fb[i])')
    data=change(data,'if (idx >= 8 || !ov_rp())','if (idx >= 64 || !ov_rp())')
    data=change(data,'g_nsimg = 8; vkGetSwapchainImagesKHR','g_nsimg = 64; vkGetSwapchainImagesKHR')
    # SIGNALLESS_IMAGES asks for more images than needed, to test this on other phones.
    data=change(data,'n = caps.maxImageCount;\n    int want = 1;','n = caps.maxImageCount;\n    { const char *e = getenv("SIGNALLESS_IMAGES"); int v = e ? atoi(e) : 0; if (v > (int)n && v <= 64) n = caps.maxImageCount && (uint32_t)v > caps.maxImageCount ? caps.maxImageCount : (uint32_t)v; }\n    int want = 1;')
    # Keep one descriptor per flight slot. Existing sr_ready() handles recreation,
    # image ownership and the fence before a slot's descriptor can be updated.
    data=change(data,'float pos[4], uv[4], alpha; } ov_quad;',
        'float pos[4], uv[4], alpha, turn; } ov_quad;\nstatic _Thread_local float ov_turn;')
    data=change(data,'const ov_quad *q) { vkCmdPushConstants','ov_quad *q) { q->turn=ov_turn; vkCmdPushConstants')
    data=change(data,'float vp[4], dst[4], uv[4], flip, sharp;','float vp[4], dst[4], uv[4], flip, turn;')
    start=data.index(b'static int sr_on(void) {')
    end=data.index(b'static int sr_ready(',start)
    data=data[:start]+b'static int sr_on(void) { return 0; }\n'+data[end:]
    data=data.replace(b'super resolution:',b'direct presentation:')
    start=data.index(b'    // a picture that grows by at least a sixteenth')
    end=data.index(b'        VkClearValue black',start)
    data=data[:start]+b'''    // Only use a single filtered sample on supported window images. Other
    // formats, multisampling and external displays stay with the transfer path.
    static int prefer_direct=-1, prev_direct=-1;
    if(prefer_direct<0){
        const char *opt=getenv("SIGNALLESS_DIRECT");
        prefer_direct=opt && atoi(opt)!=0;
    }
    int color=im->fmt==VK_FORMAT_R8G8B8A8_UNORM || im->fmt==VK_FORMAT_B8G8R8A8_UNORM ||
              im->fmt==VK_FORMAT_R8G8B8A8_SRGB || im->fmt==VK_FORMAT_B8G8R8A8_SRGB;
    int eligible=prefer_direct && !external && color && (im->usage & VK_IMAGE_USAGE_SAMPLED_BIT)
        && im->samples==1 && im->layers==1 && im->d==1 && im->levels==1 && cw>0 && ch>0;
    VkFramebuffer composed_fb=eligible && !V.has_dynrender && !turned && V.props.vendorID==0x13b5
        ? ov_fb(idx) : VK_NULL_HANDLE;
    int direct=eligible && (V.has_dynrender || (composed_fb && mikux_clear_rp)) && sr_ready(k,im);
    if(prev_direct!=direct){
        VKLOG("[Signalles] %s presentation, source %ux%u fmt %d usage %#x, crop %dx%d, picture %dx%d, panel %ux%u, transform %#x",
            direct?"direct":"transfer",im->w,im->h,im->fmt,(unsigned)im->usage,cw,ch,dw,dh,
            g_next.width,g_next.height,(unsigned)g_pre);
        prev_direct=direct;
    }
    VkImageLayout lay;
    if(direct){
        float turn=turned ? (g_pre==VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR ? 1.f : -1.f) : 0.f;
        tgt=g_simg[idx]; tview=g_sview[idx];
        turned=0;  // image and HUD vertices already target the rotated panel
'''+data[end:]
    start=data.index(b'    if(direct){')
    end=data.index(b'        lay = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;',start)
    scope=data[start:end]
    # The viewport/scissor are physical. Normalization of the picture and HUD is logical.
    scope=change(scope,'{{0, 0}, g_sext}, 1, 0, 1, &ca','{{0, 0}, g_next}, 1, 0, 1, &ca')
    scope=change(scope,'(float)g_sext.width, (float)g_sext.height, 0, 1}; VkRect2D sc = {{0, 0}, g_sext}',
        '(float)g_next.width, (float)g_next.height, 0, 1}; VkRect2D sc = {{0, 0}, g_next}')
    scope=change(scope,'(float)sh / 100.0f','turn')
    scope=change(scope,'ov_render(cb, ovm, menu, fps);','ov_turn=turn; ov_render(cb, ovm, menu, fps); ov_turn=0;')
    data=data[:start]+scope+data[end:]
    # If the legacy path covers the full window, no borders need to be cleared.
    data=change(data,'        vkCmdClearColorImage(cb, tgt,','        if(dx || dy || dw!=(int)g_sext.width || dh!=(int)g_sext.height){\n        vkCmdClearColorImage(cb, tgt,')
    data=change(data,'1, &cb_waw); }','1, &cb_waw); }\n        }')
    return data
