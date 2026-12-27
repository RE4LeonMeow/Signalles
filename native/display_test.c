// Diagnostic entry only, linked separately from the untouched game library.
// Submit a known chart via the stock renderer and observe its real overlay.
#include "gfx_vk.h"
#include "overlay_layout.h"
#include "pixel_font.h"
#include <unistd.h>
#include <time.h>

extern const uint8_t *dm_overlay_font(void);
extern ANativeWindow *dm_front_window(void);
extern uint64_t vk_present_vkimg(vkimg_t *, const int *, double);
extern void vk_pipeline_cache_save(void);
enum { W=1280, H=720 };
static PFN_vkQueuePresentKHR present;
static unsigned frames;
static int64_t origin;
static int64_t nanos(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC,&time);
    return time.tv_sec*1000000000LL + time.tv_nsec;
}
static VkResult VKAPI_CALL count_frame(VkQueue queue,const VkPresentInfoKHR *info) {
    VkResult r=present(queue,info);
    if (r==VK_SUCCESS || r==VK_SUBOPTIMAL_KHR) {
        if (!frames++) { origin=nanos(); LOG("[probe] first Vulkan present accepted"); }
        if (frames==301) LOG("[probe] 300 intervals %.2f fps",300e9/(nanos()-origin));
    }
    return r;
}
static void plot(void *data,int x,int y) {
    if ((unsigned)x<W && (unsigned)y<H) ((uint32_t*)data)[y*W+x]=0xffeeeff7;
}
static void label(void *data,int y,int scale,const char *s) {
    const uint8_t *font=dm_overlay_font();
    pf_draw(font,s,(W-pf_width(font,s)*scale)/2,y,scale,plot,data);
}
static uint32_t memory(uint32_t bits,VkMemoryPropertyFlags flags) {
    uint32_t t=vk_mem_type(bits,flags,0);
    if (t==UINT32_MAX) die("No matching memory type for chart");
    return t;
}
static void make_chart(vkimg_t *im) {
    VkMemoryRequirements req;
    VkBuffer buf;
    VkDeviceMemory mem;
    VkBufferCreateInfo bi={VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,NULL,0,W*H*4,VK_BUFFER_USAGE_TRANSFER_SRC_BIT};
    VKCHK(vkCreateBuffer(V.dev,&bi,NULL,&buf));
    vkGetBufferMemoryRequirements(V.dev,buf,&req);
    VkMemoryAllocateInfo ai={VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,NULL,req.size,
        memory(req.memoryTypeBits,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)};
    VKCHK(vkAllocateMemory(V.dev,&ai,NULL,&mem));
    VKCHK(vkBindBufferMemory(V.dev,buf,mem,0));
    uint32_t *pixels;
    VKCHK(vkMapMemory(V.dev,mem,0,VK_WHOLE_SIZE,0,(void**)&pixels));
    for (int y=0;y<H;y++) for (int x=0;x<W;x++) {
        uint32_t color=(x%64==0 || y%64==0)?0xff21191e:0xff100c10;
        if (y>=342 && y<=354 && x>=450 && x<830)
            color=0xff291300 | (60+(x-450)*190/380);
        pixels[y*W+x]=color;
    }
    label(pixels,304,4,"NX2ANDROID");
    label(pixels,407,2,"VULKAN  /  TOUCH TEST");
    label(pixels,455,2,"BACK TO EXIT");
    im->w=W; im->h=H; im->layers=im->levels=im->samples=im->d=1;
    im->fmt=VK_FORMAT_R8G8B8A8_UNORM; im->aspect=VK_IMAGE_ASPECT_COLOR_BIT;
    im->usage=VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_SAMPLED_BIT;
    VkImageCreateInfo ci={VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,NULL,0,VK_IMAGE_TYPE_2D,im->fmt,
        {W,H,1},1,1,VK_SAMPLE_COUNT_1_BIT,VK_IMAGE_TILING_OPTIMAL,im->usage};
    VKCHK(vkCreateImage(V.dev,&ci,NULL,&im->img));
    vkGetImageMemoryRequirements(V.dev,im->img,&req);
    ai.allocationSize=req.size; ai.memoryTypeIndex=memory(req.memoryTypeBits,0);
    VKCHK(vkAllocateMemory(V.dev,&ai,NULL,&im->mem));
    VKCHK(vkBindImageMemory(V.dev,im->img,im->mem,0));
    VkCommandPool pool;
    VkCommandPoolCreateInfo pc={VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,NULL,0,V.qf};
    VKCHK(vkCreateCommandPool(V.dev,&pc,NULL,&pool));
    VkCommandBuffer cmd;
    VkCommandBufferAllocateInfo alloc={VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,NULL,pool,VK_COMMAND_BUFFER_LEVEL_PRIMARY,1};
    VKCHK(vkAllocateCommandBuffers(V.dev,&alloc,&cmd));
    VkCommandBufferBeginInfo begin={VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,NULL,VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT};
    VKCHK(vkBeginCommandBuffer(cmd,&begin));
    VkImageMemoryBarrier barrier={VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,NULL,0,VK_ACCESS_TRANSFER_WRITE_BIT,
        VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_QUEUE_FAMILY_IGNORED,VK_QUEUE_FAMILY_IGNORED,
        im->img,{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1}};
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,0,NULL,1,&barrier);
    VkBufferImageCopy copy={0,0,0,{VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},{0,0,0},{W,H,1}};
    vkCmdCopyBufferToImage(cmd,buf,im->img,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&copy);
    barrier.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; barrier.dstAccessMask=VK_ACCESS_MEMORY_READ_BIT;
    barrier.oldLayout=barrier.newLayout; barrier.newLayout=im->layout=VK_IMAGE_LAYOUT_GENERAL;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,0,NULL,0,NULL,1,&barrier);
    VKCHK(vkEndCommandBuffer(cmd));
    VkSubmitInfo submit={VK_STRUCTURE_TYPE_SUBMIT_INFO,NULL,0,NULL,NULL,1,&cmd};
    VKCHK(vkQueueSubmit(V.q,1,&submit,VK_NULL_HANDLE));
    VKCHK(vkQueueWaitIdle(V.q));
    // The test process owns the chart and its allocations until it exits.
}
int __wrap_main(int argc,char **argv) {
    static vkimg_t im;
    vk_init();
    LOG("[probe] stock GPU %s API %u.%u BC=%d ASTC=%d",V.props.deviceName,
        VK_API_VERSION_MAJOR(V.props.apiVersion),VK_API_VERSION_MINOR(V.props.apiVersion),V.has_bc,V.has_astc);
    make_chart(&im);
    present=vkQueuePresentKHR;
    vkQueuePresentKHR=count_frame;
    int seen=0;
    while (dm_menu_state()<0) {
        if (!dm_front_window()) { usleep(50000); continue; }
        int64_t start=nanos();
        float x,y;
        int now=0;
        for (int s=0;s<2;s++) {
            dm_overlay_knob(s,&x,&y);
            if (x*x+y*y>.02f) now|=1<<s;
        }
        for (int i=0;i<OV_N;i++)
            if (OV_CTLS[i].kind==OV_BUTTON && dm_overlay_pressed(i,0)) now|=4;
        if ((now&5)==5) now|=8;
        const char *names[]={"left stick","right stick","button","left stick and button together"};
        for (int i=0;i<4;i++) if (now&~seen&(1<<i)) LOG("[probe] %s",names[i]);
        seen|=now;
        mtl_present_wait(vk_present_vkimg(&im,NULL,1.0/30));
        int64_t left=33333333-(nanos()-start);
        if (left>0) usleep(left/1000);
    }
    vk_pipeline_cache_save();
    LOG("[probe] %u accepted frames",frames);
    return 0;
}
