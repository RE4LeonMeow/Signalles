// EGL detection adapted from DivaMix+ (4wu4).
package xyz.signalis.meow;

import android.opengl.*;
import java.util.regex.*;

/** Detect the system GPU before loading a custom Vulkan implementation.
 * Must run on the preparation thread without a current EGL context. */
final class GpuChoice {
    static volatile String gpu="";
    static void detect(){
        if(!gpu.isEmpty())return;
        EGLDisplay d=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if(d==EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(d,null,0,null,0))return;
        EGLContext context=EGL14.EGL_NO_CONTEXT;
        EGLSurface surface=EGL14.EGL_NO_SURFACE;
        try{
            int[] attrs={EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_NONE};
            EGLConfig[] config=new EGLConfig[1];
            int[] num=new int[1];
            if(!EGL14.eglChooseConfig(d,attrs,0,config,0,1,num,0)||num[0]==0)return;
            context=EGL14.eglCreateContext(d,config[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
            if(context==EGL14.EGL_NO_CONTEXT)return;
            surface=EGL14.eglCreatePbufferSurface(d,config[0],new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);
            if(surface==EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(d,surface,surface,context))return;
            String name=GLES20.glGetString(GLES20.GL_RENDERER);
            if(name!=null)gpu=name;
        }finally{
            EGL14.eglMakeCurrent(d,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            if(surface!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(d,surface);
            if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(d,context);
            EGL14.eglTerminate(d);
        }
    }
    static int adreno(){
        Matcher m=Pattern.compile("(?i)Adreno\\D*(\\d{3})\\b").matcher(gpu);
        return m.find()?Integer.parseInt(m.group(1)):0;
    }
    static boolean mali(){return gpu.matches("(?i).*Mali[- ]G[0-9]+.*");}
}
