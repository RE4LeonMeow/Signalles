/* Specialized for the two 22-tap colour filters in SIGNALIS 1.4.
 * Keep UVs and sampling in full precision. Only colour arithmetic after
 * the last tap may use relaxed precision. Resolve all 201 fixed scalar
 * coefficients from the shader bundle's immutable C1 table at load time.
 * Return zero for unrecognized layouts, leaving the original code intact.
 * Caller provides nw+1200 words and exactly 256 coefficient bytes. */
unsigned sg_color_filter(const unsigned *w,unsigned nw,const unsigned char *c1,unsigned *out) {
    if((nw<8300 || nw>8426) || w[0]!=0x07230203 || w[3]>2048) return 0;
    unsigned types=0,fn=0,last=0,taps=0,fp=0,cbuf=0;
    unsigned char idx[2048];
    for(unsigned i=0;i<2048;i++)idx[i]=255;
    for(unsigned i=5;i<nw;) {
        unsigned n=w[i]>>16,op=w[i]&65535;
        if(!n || n>nw-i)return 0;
        if(op>=19 && op<=39 && !types)types=i;
        if(op==54){if(fn)return 0;fn=i;}
        if(op==22 && n==3 && w[i+2]==32)fp=w[i+1];
        if(op==71 && n==4 && w[i+2]==33 && w[i+3]==3)cbuf=w[i+1];
        if(op==43 && n==4 && w[i+2]<2048 && w[i+3]<16)idx[w[i+2]]=w[i+3];
        if(op==87){last=i;taps++;}
        i+=n;
    }
    if(!types || !fn || last<=fn || taps!=22 || fp!=4 || cbuf!=21)return 0;
    unsigned at=0,count=0;
    for(unsigned i=0;i<types;i++)out[at++]=w[i];
    for(unsigned i=last;i<nw;i+=w[i]>>16){
        unsigned op=w[i]&65535;
        if(op==127 || op==129 || op==133 || op==12){
            if((w[i]>>16)<4 || w[i+1]!=fp || ++count>341)return 0;
            out[at++]=(3u<<16)|71;out[at++]=w[i+2];out[at++]=0; // RelaxedPrecision
        }
    }
    if(count!=341)return 0;
    for(unsigned i=types;i<fn;i++)out[at++]=w[i];
    unsigned constants=at;
    // Each accepted pair becomes one OpConstant with the original load ID.
    // The replacement is shorter than its source. Reserve its exact size.
    at+=201*4;
    count=0;
    for(unsigned i=fn;i<nw;){
        unsigned n=w[i]>>16;
        if(i>last && (w[i]&65535)==65 && n==7 && w[i+3]==cbuf){
            if(i+11>nw || w[i+7]!=((4u<<16)|61) || w[i+8]!=fp || w[i+10]!=w[i+2] ||
               w[i+4]>=2048 || w[i+5]>=2048 || w[i+6]>=2048 || ++count>201)return 0;
            unsigned block=idx[w[i+4]],row=idx[w[i+5]],col=idx[w[i+6]];
            if(block || row>=16 || col>=4)return 0;
            const unsigned char *b=c1+16*row+4*col;
            out[constants++]=(4u<<16)|43;out[constants++]=fp;out[constants++]=w[i+9];
            out[constants++]=b[0]|((unsigned)b[1]<<8)|((unsigned)b[2]<<16)|((unsigned)b[3]<<24);
            i+=11;
        }else{
            if(at+n>nw+1200)return 0;
            for(unsigned k=0;k<n;k++)out[at++]=w[i++];
        }
    }
    return count==201?at:0;
}
