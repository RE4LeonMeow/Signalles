/* SIGNALIS 1.4 fragment programs observed on the G99. Lengths precede
 * removal of the optional interlock declaration. Other builds pass through. */
static unsigned sg_scene_size(unsigned long long key) {
    switch(key) {
    case 0x02a7547c5703d030ull: return 3310;
    case 0x03af577dfa692d2dull: return 1303;
    case 0x09c1965067efc95dull: return 774;
    case 0x12b594657b5e43bfull: return 10166;
    case 0x130681f2a1f3029eull: return 4644;
    case 0x13ca0ab324eb3d7bull: return 14519;
    case 0x15cce528cf655771ull: return 3851;
    case 0x1f47e98f27ab3f04ull: return 2845;
    case 0x2690529198271fd1ull: return 3602;
    case 0x324f4edb8e404f7full: return 1336;
    case 0x340d1f2ec9373028ull: return 10432;
    case 0x38ec50b51be9baffull: return 5285;
    case 0x3e6dc760137168cbull: return 1419;
    case 0x4480fdcdafa770b8ull: return 1336;
    case 0x4e71a6158ae43aefull: return 3584;
    case 0x55c9442a5973eddbull: return 735;
    case 0x57cc3584b6424ae3ull: return 3681;
    case 0x5937d0e53f3c31f7ull: return 735;
    case 0x5cc593130266016aull: return 5428;
    case 0x5fd0a8e1592677b8ull: return 6110;
    case 0x635a59b834032a20ull: return 1154;
    case 0x64778e328cdedd63ull: return 800;
    case 0x649bc5782c87b835ull: return 3432;
    case 0x67b46ef571ebaa77ull: return 13896;
    case 0x726f3c04f5f55be5ull: return 588;
    case 0x7f3eab80a7f0b2b6ull: return 3110;
    case 0x8e836060e8f71445ull: return 800;
    case 0x94da21319a7d0552ull: return 3482;
    case 0xa2807daac5eccc1eull: return 15404;
    case 0xa5cd7871a5cc9c09ull: return 4335;
    case 0xabde4d37fb11c976ull: return 5356;
    case 0xb50f11faced929faull: return 4618;
    case 0xc7f5ddf9bd5c7102ull: return 1460;
    case 0xd065d3887a9453e5ull: return 4385;
    case 0xe795130cc38a8a5cull: return 4594;
    case 0xee9f65558cd337e4ull: return 5494;
    case 0xeeffd94bf3cda5beull: return 2532;
    case 0xf13a9249a8ee88b3ull: return 5335;
    case 0xf7344d208eeb6ce8ull: return 2861;
    default: return 0;
    }
}

static int sg_color_op(const unsigned *x) {
    unsigned op=*x&65535;
    return op==127 || op==129 || op==131 || op==133 ||
        (op==12 && (*x>>16)>=6 && (x[4]==50 || x[4]==4 || (x[4]>=79 && x[4]<=81)));
}

/* 'out' has 4*nw words. Scratch occupies the last nw words.
 * Preserve all computations leading to sampling, control flow, bit casts,
 * packing, comparisons and non-linear math. Propagate through local
 * variables, including all reaching definitions across branch joins. */
unsigned sg_scene_filter(unsigned long long key,const unsigned *w,unsigned nw,
                         const unsigned char *c1,unsigned binding,unsigned *out) {
    unsigned size=sg_scene_size(key);
    if(!size || (nw!=size && nw+12!=size) || w[0]!=0x07230203 ||
       w[3]<32 || w[3]>nw || !c1 || !out)return 0;
    unsigned bound=w[3],type=0,fn=0,fp=0,cbuf=0,ext=0,helper=0,entry_end=nw;
    unsigned char *precise=(unsigned char*)(out+3*nw),*idx=precise+bound;
    for(unsigned i=0;i<bound;i++){precise[i]=0;idx[i]=255;}
    unsigned reversed=0;
    for(unsigned i=5;i<nw;) {
        const unsigned *x=w+i;
        unsigned n=*x>>16,op=*x&65535;
        if(!n || n>nw-i)return 0;
        if(op>=19 && op<=39 && !type)type=i;
        if(op==54 && n==5){
            if(!fn)fn=i;
            else {if(helper)return 0;helper=x[2];entry_end=i;}
        }
        if(op==11 && n==6 && x[2]==0x4c534c47 && x[3]==0x6474732e &&
           x[4]==0x3035342e && x[5]==0)ext=x[1]; // GLSL.std.450
        if(op==22 && n==3 && x[2]==32)fp=x[1];
        if(op==71 && n==4 && x[2]==33 && x[3]==binding)cbuf=x[1];
        if(op==71 && n>=3 && x[2]==0)return 0;
        if(op==43 && n==4 && x[1]!=fp && x[2]<bound && x[3]<16)idx[x[2]]=x[3];
        if(fn && !helper)out[reversed++]=i;
        i+=n;
    }
    if(!type || type>=fn || fp!=4 || !cbuf || !ext || !reversed)return 0;
    /* The two CRT programs emulate float2 -> packed half2 with a
     * round-to-nearest integer routine. Use GLSL.std.450 PackHalf2x16. */
    unsigned pack=key==0xa2807daac5eccc1eull?13:key==0x67b46ef571ebaa77ull?10:0;
    if(pack && (helper!=(pack==13?3127u:2808u) || entry_end>=nw))return 0;
    for(unsigned round=0;;round++){
        unsigned changed=0;
        if(round>32)return 0;
        for(unsigned j=reversed;j;){
            const unsigned *x=w+out[--j];
            unsigned n=*x>>16,op=*x&65535,start=1;
            if(op==62 && n==3){ // OpStore
                if(x[1]>=bound)return 0;
                if(!precise[x[1]])continue;
                start=2;
            }else if(op==61 || op==65 || op==80 || op==81 || sg_color_op(x)){
                if(n<4 || x[2]>=bound)return 0;
                if(op==65 && x[3]<bound && precise[x[3]] && !precise[x[2]]){
                    precise[x[2]]=1;changed++;
                }
                if(!precise[x[2]])continue;
                start=op==12?5:3;
            }else if(op==59 || op==54 || op==248 || op==249 || op==247)continue;
            else if(n>=4)start=op==250?1:3;
            for(unsigned a=start;a<n;a++)if(x[a]<bound && !precise[x[a]]){
                precise[x[a]]=1;changed++;
            }
        }
        if(!changed)break;
    }
    unsigned at=0,fold=0,calls=0,colors=0;
    for(unsigned i=0;i<type;i++)out[at++]=w[i];
    for(unsigned i=fn;i<entry_end;i+=w[i]>>16){
        const unsigned *x=w+i;
        if(sg_color_op(x) && x[1]==fp && !precise[x[2]]){
            if(at+3>nw)return 0;
            out[at++]=(3u<<16)|71;out[at++]=x[2];out[at++]=0;colors++;
        }
    }
    for(unsigned i=type;i<fn;i++)out[at++]=w[i];
    /* Keep access chains intact. Hoist only the matching immutable scalar
     * loads, preserving IDs, so shared pointers and other uses stay valid. */
    for(unsigned phase=0;phase<2;phase++){
        unsigned prev=0;
        for(unsigned i=fn;i<nw;){
            const unsigned *x=w+i;
            unsigned n=*x>>16,op=*x&65535;
            if(at+n+1>3*nw)return 0;
            if(op==61 && n==4 && x[1]==fp && prev && x[3]==w[prev+2]){
                const unsigned *v=w+prev;
                if(v[4]>=bound || v[5]>=bound || v[6]>=bound ||
                   idx[v[4]] || idx[v[5]]>=16 || idx[v[6]]>=4)return 0;
                if(!phase){
                    const unsigned char *b=c1+16*idx[v[5]]+4*idx[v[6]];
                    out[at++]=(4u<<16)|43;out[at++]=fp;out[at++]=x[2];
                    out[at++]=b[0]|((unsigned)b[1]<<8)|((unsigned)b[2]<<16)|((unsigned)b[3]<<24);
                    fold++;
                }
            }else if(phase && op==57 && pack){
                if(n!=5 || x[1]!=1 || x[3]!=helper || ++calls>pack)return 0;
                out[at++]=(6u<<16)|12;out[at++]=x[1];out[at++]=x[2];
                out[at++]=ext;out[at++]=58;out[at++]=x[4];
            }else if(phase)for(unsigned j=0;j<n;j++)out[at++]=x[j];
            prev=op==65 && n==7 && x[3]==cbuf?i:0;
            i+=n;
        }
    }
    return calls==pack && (fold || colors || calls)?at:0;
}
