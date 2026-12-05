package ua.home.cameras;

import android.content.Context;
import android.opengl.GLSurfaceView;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import org.bytedeco.ffmpeg.avutil.AVFrame;
import static android.opengl.GLES30.*;
import static org.bytedeco.ffmpeg.global.avutil.*;

/** Present the newest decoded YUV420 picture without converting it to an Android bitmap. */
final class LivePictureSurface extends GLSurfaceView implements GLSurfaceView.Renderer {
    private final int[] textures=new int[3];
    private final FloatBuffer vertices;
    private AVFrame pending;
    private boolean closed;
    private int program,width,height,allocatedWidth,allocatedHeight;
    volatile int displayed;

    LivePictureSurface(Context context){
        super(context);
        setEGLContextClientVersion(3);
        vertices=ByteBuffer.allocateDirect(8*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    synchronized void present(AVFrame frame){
        if(closed)return;
        if(pending!=null)av_frame_free(pending);
        pending=av_frame_clone(frame);
        requestRender();
    }

    synchronized void closePictures(){
        closed=true;
        if(pending!=null){av_frame_free(pending);pending=null;}
    }

    private static int shader(int type,String source){
        int shader=glCreateShader(type);
        glShaderSource(shader,source);glCompileShader(shader);
        return shader;
    }

    public void onSurfaceCreated(GL10 unused,EGLConfig config){
        int vertex=shader(GL_VERTEX_SHADER,"attribute vec2 p; varying vec2 uv; void main(){gl_Position=vec4(p,0.,1.);uv=vec2(.5+.5*p.x,.5-.5*p.y);}");
        int fragment=shader(GL_FRAGMENT_SHADER,"precision mediump float; varying vec2 uv; uniform sampler2D y,u,v; uniform vec3 yuvScale; uniform vec3 yuvOffset; uniform mat3 rgb; void main(){vec3 s=vec3(texture2D(y,uv).r,texture2D(u,uv).r,texture2D(v,uv).r);gl_FragColor=vec4(rgb*((s-yuvOffset)*yuvScale),1.);}");
        program=glCreateProgram();glAttachShader(program,vertex);glAttachShader(program,fragment);
        glBindAttribLocation(program,0,"p");glLinkProgram(program);glUseProgram(program);
        glDeleteShader(vertex);glDeleteShader(fragment);
        glVertexAttribPointer(0,2,GL_FLOAT,false,0,vertices);glEnableVertexAttribArray(0);
        glGenTextures(3,textures,0);
        String[] planes={"y","u","v"};
        for(int i=0;i<3;i++){
            glUniform1i(glGetUniformLocation(program,planes[i]),i);
            glActiveTexture(GL_TEXTURE0+i);glBindTexture(GL_TEXTURE_2D,textures[i]);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT,1);
        allocatedWidth=allocatedHeight=0;
    }

    public void onSurfaceChanged(GL10 unused,int w,int h){width=w;height=h;}

    public void onDrawFrame(GL10 unused){
        AVFrame frame;
        synchronized(this){frame=pending;pending=null;}
        if(frame==null)return;
        try{
            int w=frame.width(),h=frame.height();
            boolean resize=w!=allocatedWidth || h!=allocatedHeight;
            for(int i=0;i<3;i++){
                int pw=i==0?w:(w+1)/2,ph=i==0?h:(h+1)/2,stride=frame.linesize(i);
                ByteBuffer bytes=frame.data(i).capacity((long)stride*(ph-1)+pw).asByteBuffer();
                glActiveTexture(GL_TEXTURE0+i);glBindTexture(GL_TEXTURE_2D,textures[i]);
                if(resize)glTexImage2D(GL_TEXTURE_2D,0,GL_R8,pw,ph,0,GL_RED,GL_UNSIGNED_BYTE,null);
                glPixelStorei(GL_UNPACK_ROW_LENGTH,stride);
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,pw,ph,GL_RED,GL_UNSIGNED_BYTE,bytes);
            }
            glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
            allocatedWidth=w;allocatedHeight=h;
            boolean full=frame.color_range()==AVCOL_RANGE_JPEG || frame.format()==AV_PIX_FMT_YUVJ420P;
            glUniform3f(glGetUniformLocation(program,"yuvOffset"),full?0:16/255f,128/255f,128/255f);
            glUniform3f(glGetUniformLocation(program,"yuvScale"),full?1:255/219f,full?1:255/224f,full?1:255/224f);
            boolean hd=frame.colorspace()==AVCOL_SPC_BT709;
            glUniformMatrix3fv(glGetUniformLocation(program,"rgb"),1,false,hd?BT709:BT601,0);
            float scale=Math.min((float)width/w,(float)height/h);
            int vw=Math.round(w*scale),vh=Math.round(h*scale);
            glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT);
            glViewport((width-vw)/2,(height-vh)/2,vw,vh);
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            displayed++;
        }finally{av_frame_free(frame);}
    }
    private static final float[] BT709={1,1,1,0,-.1873f,1.8556f,1.5748f,-.4681f,0};
    private static final float[] BT601={1,1,1,0,-.3441f,1.772f,1.402f,-.7141f,0};
}
