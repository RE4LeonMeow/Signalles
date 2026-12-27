/* Known single-quad image effects with no fragment discard or depth
 * output. Check both stages so materials sharing a fragment shader and
 * using another mesh don't qualify. The generic copy shader is excluded. */
static int sg_quad(uint64_t vs,uint64_t fs){
    switch(fs){
    case 0x4480fdcdafa770b8ull:return vs==0x1d1bf1a3062893d4ull;
    case 0x03af577dfa692d2dull:return vs==0x8792c1dd05fa20d0ull;
    case 0xa2807daac5eccc1eull:return vs==0xd66d84c42b19675aull;
    case 0x15d21f52ca8826ffull:return vs==0xd4b3628c6c40ddd4ull;
    case 0x3e6dc760137168cbull:return vs==0x286ce0b3f9797805ull;
    case 0x12a75cbc45956aebull:return vs==0x51de155b8b532dfcull;
    case 0x4e71a6158ae43aefull:return vs==0x6f9ba147b15e4876ull;
    case 0xd1eb2f38093c0dbfull:return vs==0x2cdf6763c17e6f9dull;
    case 0x2789732c60b6cf6full:return vs==0x62f0adb1564ac05cull;
    case 0x324f4edb8e404f7full:return vs==0xe76a74fa615f46dbull;
    case 0x81e48b3883a0e089ull:return vs==0x952e8040f8d010c2ull;
    case 0x6e55047b518b28d6ull:return vs==0xf09e1f23b159e6c1ull;
    case 0x635a59b834032a20ull:return vs==0xb69d12c3263f823cull;
    case 0x36a0b602bee05f9bull:return vs==0xa1afcd838f7b3172ull;
    case 0xc7f5ddf9bd5c7102ull:return vs==0x5d45b18a9015856cull;
    default:return 0;
    }
}
static void sg_tiles(void){
    if(S.pass_open!=2 || P_cleared || S.ncol!=1 || !S.sh[0] || !S.sh[1] ||
       S.sh[2] || S.rast_discard || S.samples!=1 || S.ms.a2c || S.poly.mode!=2 || S.poly.cull ||
       !P_ca[0].imageView || P_ca[0].loadOp!=VK_ATTACHMENT_LOAD_OP_LOAD ||
       P_ca[0].resolveImageView || (S.chmask.mask&15)!=15 || (S.color.blend_en&1) ||
       !(S.sh[1]->out_locs&1) || scene_factor!=1.f || V.props.vendorID!=0x13b5 ||
       S.vp[0][0]!=0 || S.vp[0][1]!=0 || S.vp[0][2]!=S.pass_w || S.vp[0][3]!=S.pass_h ||
       (S.daspect && (S.ds.st || (S.ds.dt && cmpop(S.ds.df)!=VK_COMPARE_OP_ALWAYS))) ||
       !sg_quad(S.sh[0]->key,S.sh[1]->key))return;
    VkRect2D sc=scissor_rect();
    if(sc.offset.x || sc.offset.y || sc.extent.width!=S.pass_w || sc.extent.height!=S.pass_h)return;
    static int enabled=-1,ab;
    if(enabled<0){
        enabled=getenv("SIGNALLESS_SPRITES") && !getenv("SIGNALLESS_NO_TILES");
        ab=getenv("SIGNALLESS_AB_TILES")!=NULL;
    }
    if(!enabled)return;
    static uint64_t frame;
    static unsigned saved,depth;
    int use=!ab || (g_tex_frame/600)%2==0;
    if(g_tex_frame!=frame){
        if(!frame || (frame/600!=g_tex_frame/600))
            VKLOG("[Signalles] frame %llu tiles %s, prior frame avoided %u colour loads and %u depth attachments",
                  (unsigned long long)g_tex_frame,use?"on":"off",saved,depth);
        frame=g_tex_frame;saved=depth=0;
    }
    if(!use)return;
    P_ca[0].loadOp=VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    saved++;
    /* Do not attach untouched depth/stencil. A subsequent draw that
     * needs either will end this pass and bind the original attachment. */
    if(S.daspect && (!S.ds.dt || !S.ds.dw) && !S.ds.st && !g_lrz_touch &&
       P_da.loadOp==VK_ATTACHMENT_LOAD_OP_LOAD && (!P_sa.imageView || P_sa.loadOp==VK_ATTACHMENT_LOAD_OP_LOAD)){
        P_ri.pDepthAttachment=NULL;P_ri.pStencilAttachment=NULL;
        P_da.imageView=P_sa.imageView=VK_NULL_HANDLE;
        P_att[8].im=NULL;S.daspect=0;S.dfmt=VK_FORMAT_UNDEFINED;
        sg_no_depth=1;depth++;
    }
}
