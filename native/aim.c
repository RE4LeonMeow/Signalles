/* SIGNALIS keeps turning a first-person room while its pointer rests at the edge of the
 * picture, also after the stick is back in the middle. With an on-screen stick that looks like
 * stick drift. EventScreen3DCam.Update has a way out for "not at an edge". The first patch takes it
 * whenever the Move stick is in the middle (below 14 percent). The second takes the same way out when
 * a touch moved the pointer, because a lifted finger leaves the pointer where it was.
 * Only for the 1.4 build this was read from, and only when every old instruction is as expected. */
#include <stdint.h>
#include <string.h>
#define SG_AIM_BUILD "c32a27e10515b7b8c25465b4eacf1b45"
static const struct { uint32_t at,n; uint32_t old[15],now[15]; } sg_aim_rows[]={
    {0x209ae0c,15,
     {0xf9405c08,0xbd400500,0x1e212000,0x5400050c,0x3944cc09,0x361000e9,0xb940e009,0x350000a9,
      0x97894a71,0xf94002a0,0xf9405c08,0xbd400500,0x529ae149,0x72a79469,0x1e270121},
     {0xbd400500,0xf94002c9,0xf9405d29,0xf9404529,0x2d470d22,0x1e220842,0x1f030862,0x529ae149,
      0x72a79469,0x1e270124,0x1e242040,0x54007784,0x1e212000,0x540003cc,0x1e204081}},
    {0x209a9d4,1,{0x1e212000},{0x140004d1}},
};
/* 1: both applied, 0: nothing changed. */
static int sg_aim_patch(const char *name,const char *build,uint8_t *base,uint64_t size){
    if(strcmp(name,"main") || strcmp(build,SG_AIM_BUILD))return 0;
    for(unsigned i=0;i<sizeof sg_aim_rows/sizeof *sg_aim_rows;i++)
        if(sg_aim_rows[i].at+4ull*sg_aim_rows[i].n>size ||
           memcmp(base+sg_aim_rows[i].at,sg_aim_rows[i].old,4*sg_aim_rows[i].n))return 0;
    for(unsigned i=0;i<sizeof sg_aim_rows/sizeof *sg_aim_rows;i++)
        memcpy(base+sg_aim_rows[i].at,sg_aim_rows[i].now,4*sg_aim_rows[i].n);
    return 1;
}
