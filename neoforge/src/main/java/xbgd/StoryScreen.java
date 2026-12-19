package xbgd;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.*;
import net.minecraft.util.FormattedCharSequence;
import java.util.*;
import java.util.regex.Pattern;

final class StoryScreen extends Screen {
    private final DialogBook book;
    private final Screen parent;
    private int page, pressed=-2;
    private long began, previousFrame;
    private boolean revealed;
    private List<FormattedCharSequence> lines;
    private final List<Option> options=new ArrayList<>();
    private final float[] hover=new float[4];
    private float textScale;
    private int top, left, panelW, panelH, glyphs;
    private static final Pattern TAG=Pattern.compile("<#([\\da-fA-F]{6}|[\\da-fA-F]{3})>|</>");
    private record Option(int x,int y,int w,int h,List<FormattedCharSequence> lines) {
        boolean contains(double mx,double my){return mx>=x && mx<x+w && my>=y && my<y+h;}
    }
    StoryScreen(DialogBook book,Screen parent){
        super(Component.literal("剧情对话"));this.book=book;this.parent=parent;
    }
    static MutableComponent rich(String raw){
        var result=Component.empty();
        if(raw==null)return result;
        var matcher=TAG.matcher(raw);
        var colors=new ArrayDeque<Integer>();
        int offset=0;
        while(matcher.find()){
            append(result,raw.substring(offset,matcher.start()),colors);
            String hex=matcher.group(1);
            if(hex==null){if(!colors.isEmpty())colors.pop();}
            else{
                if(hex.length()==3)hex=hex.replaceAll("(.)","$1$1");
                colors.push(Integer.parseInt(hex,16));
            }
            offset=matcher.end();
        }
        append(result,raw.substring(offset),colors);
        return result;
    }
    private static void append(MutableComponent out,String text,Deque<Integer> colors){
        if(text.isEmpty())return;
        var part=Component.literal(text).withStyle(s->s.withBold(true));
        if(!colors.isEmpty())part.withStyle(s->s.withColor(colors.peek()));
        out.append(part);
    }
    @Override protected void init(){layout();}
    private void layout(){
        var node=book.pages().get(page);
        panelW=width/2;left=(width-panelW)/2;
        textScale=Math.max(.65f,height*.025f/8);
        var body=rich(node.text());
        for(int i=0;i<16;i++){
            lines=font.split(body,Math.max(10,(int)(panelW*.83f/textScale)));
            if(lines.size()*12*textScale<height*.36)break;
            textScale*=.88f;
        }
        panelH=Math.max((int)(height*.25),Math.round(lines.size()*12*textScale+16));
        top=height-panelH-Math.max(3,height/50);
        glyphs=0;
        for(var line:lines)line.accept((i,s,c)->{glyphs++;return true;});
        options.clear();
        var choices=node.choices();
        boolean single=choices.size()==1;
        int y=top-(single?Math.round(panelH*.21f):9);
        int optionX=left+Math.round(panelW*(single?.85f:.8f));
        for(int i=choices.size()-1;i>=0;i--){
            var label=rich(choices.get(i).label());
            var wrapped=font.split(label,Math.max(45,width/3-14));
            int w=wrapped.stream().mapToInt(font::width).max().orElse(0)+18;
            int h=wrapped.size()*font.lineHeight+8;
            y-=h;
            options.addFirst(new Option(Math.min(width-w-5,optionX),y,w,h,wrapped));
            y-=3;
        }
        if(began==0)began=Util.getMillis();
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        long now=Util.getMillis(), age=now-began;
        float open=MealArt.smooth(age/280f);
        float dt=Math.clamp(now-previousFrame,0,50);previousFrame=now;
        var node=book.pages().get(page);
        g.pose().pushPose();g.pose().translate(width/2f,height,0);
        float scale=.25f+.75f*MealArt.springIn(age/280f);
        g.pose().scale(scale,scale,1);g.pose().translate(-width/2f,-height,0);
        MealArt.roundedPanel(g,left,top,panelW,panelH,Math.min(panelH/2,panelW/7),ToolWheel.color(0xffedead7,open));
        var speaker=rich(node.speaker());
        if(!speaker.getString().isBlank()){
            int x=left+panelW/24;
            float fit=Math.min(1,(panelW-28f)/Math.max(1,font.width(speaker)));
            int w=(int)Math.ceil(font.width(speaker)*fit)+16;
            MealArt.roundedPanel(g,x,top-7,w,15,7,ToolWheel.color(0xffdfbf7c,open));
            g.pose().pushPose();g.pose().translate(x+8,top-3,0);g.pose().scale(fit,1,1);
            g.drawString(font,speaker,0,0,0xff735c35,false);g.pose().popPose();
        }
        g.drawString(font,"❞",left+panelW-16,top+3,0xffdcd8c0,false);
        float progress=revealed?1:Math.clamp((age-280)/1000f,0,1);
        int[] remaining={(int)(glyphs*progress)};
        g.pose().pushPose();g.pose().translate(left+panelW*.085f,top+(panelH-lines.size()*12*textScale)/2f,0);
        g.pose().scale(textScale,textScale,1);
        int y=0;
        for(var line:lines){
            FormattedCharSequence prefix=sink->line.accept((idx,style,code)->remaining[0]-->0 && sink.accept(idx,style,code));
            g.drawString(font,prefix,0,y,0xff715a39,false);y+=12;
        }
        g.pose().popPose();
        if(options.isEmpty()){
            if(progress==1)g.drawCenteredString(font,"▾",width/2,top+panelH-8,0xffba964e);
            else if(age>280)for(int i=0;i<3;i++)MealArt.disc(g,width/2-5+i*5,top+panelH-9,2,
                    i==(age/180)%3?0xffdfbd74:0xffc6a568);
        }
        g.pose().popPose();
        if(progress<1)return;
        float appear=revealed?1:MealArt.smooth((age-1280)/190f);
        for(int i=0;i<options.size();i++){
            Option b=options.get(i);
            hover[i]+=((b.contains(mx,my)&&pressed!=i?1:0)-hover[i])*(1-(float)Math.exp(-dt/60));
            g.pose().pushPose();g.pose().translate(b.x+b.w/2f+(1-appear)*12,b.y+b.h/2f,0);
            float s=1+.04f*hover[i];g.pose().scale(s,s,1);
            MealArt.roundedPanel(g,-b.w/2,-b.h/2,b.w,b.h,Math.min(9,b.h/2),ToolWheel.color(MealArt.DARK,appear));
            if(appear>.03)for(int j=0;j<b.lines.size();j++)
                g.drawString(font,b.lines.get(j),-b.w/2+9,-b.h/2+4+j*font.lineHeight,ToolWheel.color(MealArt.LIGHT,appear),false);
            g.pose().popPose();
        }
    }
    private int at(double x,double y){
        for(int i=0;i<options.size();i++)if(options.get(i).contains(x,y))return i;
        return options.isEmpty()?-1:-2;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        pressed=-2;
        if(button!=0)return false;
        if(!revealed && Util.getMillis()-began<1280){revealed=true;return true;}
        pressed=at(x,y);return true;
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(button==0 && pressed!=-2 && pressed==at(x,y))advance(pressed);
        pressed=-2;return true;
    }
    private void advance(int option){
        var node=book.pages().get(page);
        int target=book.target(page,option<0?node.next():node.choices().get(option).next());
        if(target<0){onClose();return;}
        page=target;revealed=false;began=Util.getMillis();Arrays.fill(hover,0);layout();
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
}
