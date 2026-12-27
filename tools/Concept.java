import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Lossless alpha crop, nearest-neighbour scaling and atlas packing of the launcher artwork. */
public class Concept {
    static File input=new File(new File("art").isDirectory()?"art":"../Signalis concept"), pad=new File(input,"touch controls signalis");
    static File out=new File("build/concept");
    static StringBuilder theme=new StringBuilder("alpha\t1.0\n"), layout=new StringBuilder();
    static BufferedImage atlas,preview;
    static int x,y,row,heldOffset;
    static String shape;
    static double scale;
    static final Map<String,double[]> targets=new HashMap<>();
    static BufferedImage crop(File file)throws Exception{
        BufferedImage im=ImageIO.read(file);
        int left=im.getWidth(),right=-1,top=im.getHeight(),bottom=-1;
        for(int j=0;j<im.getHeight();j++)for(int i=0;i<im.getWidth();i++)
            if((im.getRGB(i,j)>>>24)>0){left=Math.min(i,left);right=Math.max(i,right);top=Math.min(j,top);bottom=Math.max(j,bottom);}
        if(right<left) throw new IOException("Empty "+file);
        return im.getSubimage(left,top,right-left+1,bottom-top+1);
    }
    static void logo()throws Exception{
        BufferedImage im=crop(new File(input,"Signalles.png"));
        BufferedImage dst=new BufferedImage(im.getWidth(),im.getHeight(),BufferedImage.TYPE_INT_ARGB);
        int k=0,space=0;
        for(int i=0;i<im.getWidth();i++){
            boolean used=false;
            for(int j=0;j<im.getHeight();j++)if((im.getRGB(i,j)>>>24)>0)used=true;
            if(!used && ++space>50) continue;
            if(used)space=0;
            for(int j=0;j<im.getHeight();j++)dst.setRGB(k,j,im.getRGB(i,j));
            k++;
        }
        ImageIO.write(dst.getSubimage(0,0,k,dst.getHeight()),"png",new File(out,"wordmark.png"));
        ImageIO.write(crop(new File(input,"button.png")),"png",new File(out,"bar.png"));
    }
    static void sprite(String key,String file,String dir,double w,double h,double dx,double dy,boolean knob)throws Exception{
        BufferedImage im=crop(new File(pad,file+".png"));
        int sw=(int)Math.round(w*scale*3),sh=(int)Math.round(h*scale*3);
        if(x+sw+3>1024){y+=row+6;x=3;row=0;}
        if(y+sh+3>heldOffset)throw new IOException("Atlas overflow");
        Graphics2D g=atlas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(im,x,y,sw,sh,null);g.dispose();
        double ox=dx*scale-sw/6.,oy=dy*scale-sh/6.;
        // The native renderer already selects a held sprite independently for each finger.
        // Dim only the RGB of that copy. The player's opacity and the source art stay intact.
        if(!knob) for(int j=0;j<sh;j++)for(int i=0;i<sw;i++){
            int v=atlas.getRGB(x+i,y+j);
            int dim=(v&0xff000000) | ((v>>16&255)*3/4<<16) | ((v>>8&255)*3/4<<8) | (v&255)*3/4;
            atlas.setRGB(x+i,y+j+heldOffset,dim);
        }
        for(String state:knob?new String[]{"knob"}:new String[]{"idle","held"})
            theme.append(String.format(Locale.ROOT,"sprite\t%s\t%s\t%s\t%s\t%d\t%d\t%d\t%d\t%.4f\t%.4f\n",
                shape,key,dir,state,x,y+(state.equals("held")?heldOffset:0),sw,sh,ox,oy));
        double[] target=targets.get(key);
        Graphics2D p=preview.createGraphics();
        p.drawImage(atlas.getSubimage(x,y,sw,sh),(int)Math.round((target[0]+ox)*3),(int)Math.round((target[1]+oy)*3),null);p.dispose();
        x+=sw+6;row=Math.max(row,sh);
    }
    static void generate(String kind,Path original)throws Exception{
        shape=kind;boolean phone=kind.equals("phone");
        int width=phone?685:490;scale=phone?1:.76;
        heldOffset=phone?608:512;
        atlas=new BufferedImage(1024,heldOffset*2,BufferedImage.TYPE_INT_ARGB);
        preview=new BufferedImage(width*3,924,BufferedImage.TYPE_INT_ARGB);
        x=y=3;row=0;
        theme.append("layout\t"+kind+"\t"+width+"\t308\t"+kind+".png\t3\t"+(23*scale)+"\n");
        for(String line:Files.readAllLines(original)){
            if(!line.startsWith(kind+"\t"))continue;
            String[] v=line.split("\t");String name=v[1];
            boolean right=Arrays.asList("a","b","x","y","r","zr","rs","stick_r").contains(name);
            int anchor=right?2:0;
            double cx=0,cy=0,w=0,h=0;
            String file=name.toUpperCase(Locale.ROOT);
            switch(name){
                case "stick_l":case "stick_r":
                    cx=name.equals("stick_l")?134:255;cy=name.equals("stick_l")?181:230;w=h=84;file="stick behind";break;
                case "dpad":cx=255;cy=230;w=h=113;break;
                case "a":case "b":case "x":case "y":
                    cx=134+(name.equals("a")?-47:name.equals("y")?47:0);
                    cy=181+(name.equals("x")?-47:name.equals("b")?47:0);
                    w=h=46;if(name.equals("a")||name.equals("x"))file=name;break;
                case "l":case "r":case "zl":case "zr":
                    cx=name.length()==1?177:80;cy=65;w=61;h=39;break;
                case "ls":case "rs":cx=232;cy=125;w=h=32;file=right?"R3":"L3";break;
                case "menu":anchor=1;cy=20;w=35;h=23;file="settings";break;
                case "plus":case "minus":anchor=1;cx=name.equals("plus")?67:-67;cy=23;w=24;h=18;file=name.equals("plus")?"+":"-";break;
                default:throw new IOException(name);
            }
            if(right)cx=-cx;
            cx*=scale;
            // Pull the two lower clusters in equally on narrower phones.
            if(anchor!=1 && !phone)cy=cy<100?cy+9:cy;
            targets.put(name,new double[]{anchor*width/2.+cx,cy});
            v[3]=Double.toString(anchor*.5);v[4]=Double.toString(cx/308);v[5]=Double.toString(cy/308);
            v[6]=Double.toString(Math.max(w,33)*scale/308);v[7]=Double.toString(Math.max(h,32)*scale/308);
            layout.append(String.join("\t",v)).append('\n');
            if(name.equals("dpad")){
                sprite(name,"up arrow","up",34,34,0,-40,false);
                sprite(name,"down arrow","down",34,34,0,40,false);
                sprite(name,"left arrow","left",34,34,-40,0,false);
                sprite(name,"right arrow","right",34,34,40,0,false);
            }else{
                sprite(name,file,"-",w,h,0,0,false);
                if(name.startsWith("stick"))sprite(name,"stick","-",38,38,0,0,true);
            }
        }
        ImageIO.write(atlas,"png",new File(out,kind+".png"));
        ImageIO.write(preview,"png",new File(out,kind+"-preview.png"));
    }
    public static void main(String[] args)throws Exception{
        out.mkdirs();logo();
        for(String shape:new String[]{"tablet","phone"})generate(shape,Paths.get(args[0]));
        Files.writeString(new File(out,"theme.tsv").toPath(),theme);
        Files.writeString(new File(out,"layout.tsv").toPath(),layout);
    }
}
