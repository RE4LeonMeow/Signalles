/* Factor the two shared kernels out of the three colour projections.
 * For a fixed row m and weights h, sum(h[i]*dot(rgb[i],m)) equals
 * dot(sum(h[i]*rgb[i]),m). Keep just two RGB accumulators live and
 * reuse the first for both chroma rows. Input is sg_color_filter output.
 * All taps, addresses, weights and final colour conversion come from the
 * installed bundle. The caller allocates nw+1600 words. */
unsigned sg_fir(const unsigned *w,unsigned nw,const unsigned char *c1,unsigned *out){
    if(nw<7900 || nw>8200 || w[0]!=0x07230203 || (w[3]!=1615 && w[3]!=1633))return 0;
    unsigned b=w[3]==1633;
    unsigned vec=b?50:42,ext=b?265:241,base=b?229:221;
    unsigned taps=0,start=0,fn=0,tail=0,cut=0,lo=0,hi=0;
    for(unsigned i=5;i<nw;){
        unsigned n=w[i]>>16,op=w[i]&65535;
        if(!n || i+n>nw)return 0;
        if(op==54)fn=i;
        if(op>=19 && op<=39 && !start)start=i;
        if(op==87){
            unsigned j=i+n;
            if(n<5 || j+8>nw || w[j]!=((8u<<16)|79) || w[j+1]!=vec ||
               w[j+3]!=w[i+2] || w[j+4]!=w[i+2] ||
               w[j+5] || w[j+6]!=1 || w[j+7]!=2)return 0;
            taps++;cut=j+8;lo=w[j+2];
        }
        if(!tail && op==65 && n==5 && w[i+3]==32){tail=i;hi=w[i+2];}
        i+=n;
    }
    if(!start || start>=fn || fn>=cut || taps!=22 || cut>=tail || hi<=lo)return 0;
    unsigned at=0,id=w[3],scalar[48],weight[44],rows[3];
    for(unsigned j=0;j<5;j++)out[at++]=w[j];
    for(unsigned i=5;i<fn;i+=w[i]>>16){
        unsigned n=w[i]>>16;
        if((w[i]&65535)==71 && n==3 && !w[i+2] && w[i+1]>lo && w[i+1]<hi)continue;
        if(i==start){
            // Relax only the new vector arithmetic and final dot products.
            for(unsigned j=0;j<47;j++){
                out[at++]=(3u<<16)|71;out[at++]=w[3]+j;out[at++]=0;
            }
        }
        for(unsigned j=0;j<n;j++)out[at++]=w[i+j];
    }
    id+=47;
    for(unsigned j=0;j<47;j++){
        const unsigned char *v=c1+4*(b+j);
        unsigned bits=v[0]|((unsigned)v[1]<<8)|((unsigned)v[2]<<16)|((unsigned)v[3]<<24);
        if(j<2)bits^=0x80000000u;
        out[at++]=(4u<<16)|43;out[at++]=4;out[at++]=scalar[j]=id++;out[at++]=bits;
    }
    for(unsigned j=0;j<44;j++){
        unsigned coeff=j<2?(j?(b?1304:1287):(b?975:958)):scalar[j==43?41:4+j];
        out[at++]=(6u<<16)|44;out[at++]=vec;out[at++]=weight[j]=id++;
        for(unsigned k=0;k<3;k++)out[at++]=coeff;
    }
    unsigned matrix[9]={b?660u:642u,scalar[1],scalar[5],
                        scalar[2],scalar[3],scalar[4],
                        b?1330u:1313u,scalar[0],b?1328u:1311u};
    for(unsigned j=0;j<3;j++){
        out[at++]=(6u<<16)|44;out[at++]=vec;out[at++]=rows[j]=id++;
        for(unsigned k=0;k<3;k++)out[at++]=matrix[3*j+k];
    }
    unsigned cur=w[3],tap=0;
    for(unsigned i=fn;i<cut;){
        unsigned n=w[i]>>16,op=w[i]&65535;
        if(op==87)n+=8;
        for(unsigned j=0;j<n;j++)out[at++]=w[i+j];
        if(op==87){
            unsigned rgb=w[i+n-6];
            for(unsigned k=0;k<2;k++){
                out[at++]=tap?((8u<<16)|12):((5u<<16)|133);
                out[at++]=vec;out[at++]=cur;
                if(tap){out[at++]=ext;out[at++]=50;}
                out[at++]=rgb;out[at++]=weight[2*tap+k];
                if(tap)out[at++]=cur-2;
                cur++;
            }
            tap++;
        }
        i+=n;
    }
    for(unsigned k=0;k<3;k++){
        out[at++]=(5u<<16)|148;out[at++]=4;out[at++]=cur;
        out[at++]=w[3]+42+(k==1);out[at++]=rows[k];
        out[at++]=(3u<<16)|62;out[at++]=base+2*k;out[at++]=cur++;
    }
    if(tap!=22 || at+nw-tail>nw+1600)return 0;
    for(unsigned j=tail;j<nw;j++)out[at++]=w[j];
    out[3]=id;
    return at;
}
