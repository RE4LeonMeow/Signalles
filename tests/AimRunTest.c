// Runs the real replaced instructions with made-up stick and pointer values.
#include <stdio.h>
#include <stdlib.h>
#include <sys/mman.h>
#include "aim.c"
static int run(uint32_t *code,float px,float sx,float sy,int mouse){
    float stat[4]={0,px,.5f,0};                 // class statics: +4 pointer x
    static char input[0x200],pstat[0x200],cls[0x200];
    *(float*)(input+0x38)=sx;*(float*)(input+0x3c)=sy;
    *(void**)(pstat+0x88)=input;*(void**)(cls+0xb8)=pstat;void *slot=cls;
    register uint64_t r asm("x0")=0;
    register float *x8 asm("x8")=stat; register void *x22 asm("x22")=&slot; register uint32_t *x10 asm("x10")=code+(mouse?0x400/4:0);
    float hi=.98f;
    asm volatile("fmov s1,%w3\n blr x10":"+r"(r),"+r"(x8):"r"(x22),"r"(*(uint32_t*)&hi),"r"(x10):"x9","x30","v0","v1","v2","v3","v4","memory","cc");
    return (int)r;
}
static void put(uint32_t *c,int v){c[0]=0xd2800000u|(uint32_t)v<<5;c[1]=0xd65f03c0;}
int main(void){
    uint32_t *m=mmap(0,0x4000,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANON,-1,0);
    memcpy(m,sg_aim_rows[0].now,60);
    // Fall through: compare with the low limit left in s1, as the game's next instructions do.
    m[15]=0x1e212000; m[16]=0x54000044; put(m+17,3);          // fcmp s0,s1; b.mi +8 -> low edge
    m[16]=0x54000064; put(m+17,3); put(m+19,2);                // b.mi to 2
    put(m+0xac/4,1); put(m+0xf1c/4,4);                         // high edge, stick released
    m[0x400/4]=sg_aim_rows[1].now[0]; put(m+(0x400+0x1344)/4,5);
    mprotect(m,0x4000,PROT_READ|PROT_EXEC);__builtin___clear_cache((char*)m,(char*)m+0x4000);
    struct {float px,sx,sy;int want;} t[]={{1,0,0,4},{0,0,0,4},{1,-0.f,.05f,4},{0,.09f,-.09f,4},{1,1,0,1},{1,0,-1,1},{1,.3f,.3f,1},{0,-1,0,2},{0,0,.2f,2},{.5f,1,0,3},{.5f,0,0,4}};
    int bad=0;
    for(unsigned i=0;i<sizeof t/sizeof*t;i++){int got=run(m,t[i].px,t[i].sx,t[i].sy,0);if(got!=t[i].want){bad++;printf("pointer %g stick %g %g: %d, expected %d\n",t[i].px,t[i].sx,t[i].sy,got,t[i].want);}}
    if(run(m,1,1,1,1)!=5){bad++;puts("touch pointer still turns");}
    uint8_t zero[64]={0};
    if(sg_aim_patch("main",SG_AIM_BUILD,zero,sizeof zero)||sg_aim_patch("sdk",SG_AIM_BUILD,zero,64)||sg_aim_patch("main","other",zero,64)){bad++;puts("patched wrong code");}
    printf("%s, %d wrong\n",bad?"FAILED":"Camera fix runs as intended",bad);return bad;
}
