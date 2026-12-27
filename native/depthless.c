/* Any first draw without a depth or stencil test can run without that
 * attachment. A later draw that needs it ends the pass and binds it again,
 * and the shader pair that opened it is then left alone. */
static void sg_depthless(void){
    if(S.pass_open!=2 || sg_no_depth || !(sg_pass_flags()&2) || P_cleared || S.ncol!=1 || S.samples!=1 ||
       !S.daspect || S.ds.dt || S.ds.st || S.rast_discard || !S.sh[0] || !S.sh[1] || !P_ca[0].imageView || g_lrz_touch ||
       P_da.loadOp!=VK_ATTACHMENT_LOAD_OP_LOAD || (P_sa.imageView && P_sa.loadOp!=VK_ATTACHMENT_LOAD_OP_LOAD))return;
    uint64_t key=S.sh[0]->key*3^S.sh[1]->key^((uint64_t)S.pass_w<<32);
    if(!key || sg_split[key%64]==key)return;
    P_ri.pDepthAttachment=NULL;P_ri.pStencilAttachment=NULL;
    P_da.imageView=P_sa.imageView=VK_NULL_HANDLE;
    P_att[8].im=NULL;S.daspect=0;S.dfmt=VK_FORMAT_UNDEFINED;
    sg_no_depth=1;sg_detach_key=key;
}
