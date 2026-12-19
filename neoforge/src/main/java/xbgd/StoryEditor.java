package xbgd;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.Consumer;

final class StoryEditor extends Screen {
    private final ArrayList<DialogBook.Page> pages;
    private String name,note;
    String status="";
    private int page,section,choice,sidebar,first;
    private final List<RunnableLabel> labels=new ArrayList<>();
    private record RunnableLabel(int x,int y,String text){}
    private static final class Key extends Button {
        Key(int x,int y,int w,String label,Runnable action){
            super(x,y,w,17,Component.literal(label),b->action.run(),DEFAULT_NARRATION);
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
            MealArt.roundedPanel(g,getX(),getY(),width,height,6,isHoveredOrFocused()?0xff806743:MealArt.DARK);
            var font=net.minecraft.client.Minecraft.getInstance().font;
            String text=font.plainSubstrByWidth(getMessage().getString(),width-6);
            g.drawString(font,text,getX()+(width-font.width(text))/2,getY()+5,MealArt.LIGHT,false);
        }
    }
    StoryEditor(String name,DialogBook book){
        super(Component.literal("对话编辑器"));this.name=name;note=Objects.toString(book.note(),"");
        pages=new ArrayList<>(book.pages());
    }
    private DialogBook.Page node(){return pages.get(page);}
    private void change(String field,String value){
        var p=node();
        pages.set(page,new DialogBook.Page(field.equals("id")?value:p.id(),field.equals("speaker")?value:p.speaker(),
                field.equals("text")?value:p.text(),field.equals("next")?value:p.next(),p.choices(),
                field.equals("reward")?value:p.reward()));
    }
    private void choices(List<DialogBook.Choice> values){
        var p=node();pages.set(page,new DialogBook.Page(p.id(),p.speaker(),p.text(),p.next(),List.copyOf(values),p.reward()));
    }
    private void button(int x,int y,int w,String label,Runnable action){addRenderableWidget(new Key(x,y,w,label,action));}
    private void field(int x,int y,int w,String title,String value,int limit,Consumer<String> setter){
        labels.add(new RunnableLabel(x,y,title));
        var edit=new EditBox(font,x,y+11,w,16,Component.literal(title));
        edit.setMaxLength(limit);edit.setValue(Objects.toString(value,"").replace("\n","\\n"));
        edit.setResponder(s->setter.accept(s.replace("\\n","\n")));addRenderableWidget(edit);
    }
    @Override protected void init(){
        clearWidgets();labels.clear();sidebar=Math.clamp(width/4,68,125);
        int visible=Math.max(1,(height-91)/19);
        first=Math.clamp(first,0,Math.max(0,pages.size()-visible));
        for(int i=first;i<Math.min(first+visible,pages.size());i++){
            int index=i;
            button(7,29+(i-first)*19,sidebar-14,(page==i?"● ":"")+pages.get(i).id(),()->{page=index;choice=0;init();});
        }
        int navY=height-57;
        button(7,navY,(sidebar-16)/2,"↑",()->{first--;init();});
        button(8+(sidebar-16)/2,navY,(sidebar-16)/2,"↓",()->{first++;init();});
        button(7,height-36,(sidebar-16)/2,"＋段",()->{
            String id;int suffix=pages.size()+1;
            var ids=pages.stream().map(DialogBook.Page::id).toList();
            do{id="page"+suffix++;}while(ids.contains(id));
            pages.add(new DialogBook.Page(id,"","新对话","next",List.of(),""));
            page=pages.size()-1;first=page;section=choice=0;init();
        });
        button(8+(sidebar-16)/2,height-36,(sidebar-16)/2,"删段",()->{
            if(pages.size()==1){status="至少保留一段对话";return;}
            pages.remove(page);page=Math.min(page,pages.size()-1);choice=0;init();
        });
        int x=sidebar+8,w=width-x-8;
        String[] tabs={"段落","选项","文件"};
        for(int i=0;i<3;i++){int tab=i;button(x+i*w/3,7,w/3-2,(section==i?"● ":"")+tabs[i],()->{section=tab;init();});}
        var p=node();
        if(section==0){
            int half=w/2;
            field(x,31,half-2,"段落编号",p.id(),48,v->change("id",v));
            field(x+half,31,w-half,"说话人",p.speaker(),256,v->change("speaker",v));
            field(x,63,w,"正文（\\n 换行）",p.text(),2048,v->change("text",v));
            field(x,95,half-2,"无选项时前往",p.next(),48,v->change("next",v));
            field(x+half,95,w-half,"离段奖励图标",p.reward(),128,v->change("reward",v));
        }else if(section==1){
            var list=new ArrayList<>(p.choices());
            int step=Math.max(24,w/6);
            for(int i=0;i<list.size();i++){int n=i;button(x+i*step,32,step-2,(i==choice?"● ":"")+(i+1),()->{choice=n;init();});}
            if(list.size()<4)button(x+4*step,32,step-2,"＋",()->{
                var updated=new ArrayList<>(node().choices());
                updated.add(new DialogBook.Choice("继续","next"));choices(updated);choice=updated.size()-1;init();
            });
            if(!list.isEmpty()){
                button(x+5*step,32,step-2,"−",()->{
                    var updated=new ArrayList<>(node().choices());
                    updated.remove(choice);choices(updated);choice=Math.max(0,choice-1);init();
                });
                var c=list.get(choice);
                field(x,59,w,"按钮文字（\\n 换行）",c.label(),128,v->updateChoice(v,null));
                field(x,92,w-43,"前往段落",c.next(),48,v->updateChoice(null,v));
                button(x+w-40,102,40,"切换",()->{
                    var targets=new ArrayList<>(List.of("next","end"));pages.forEach(n->targets.add(n.id()));
                    String current=node().choices().get(choice).next();
                    updateChoice(null,targets.get((targets.indexOf(current)+1)%targets.size()));init();
                });
            }else labels.add(new RunnableLabel(x,63,"无选项 · 点击对话继续"));
        }else{
            field(x,32,w,"文件名",name,69,v->name=v);
            field(x,67,w,"对话备注",note,1024,v->note=v);
        }
        button(x,height-24,w/2-2,"预览播放",()->submit(false));
        button(x+w/2,height-24,w-w/2,"保存到文件",()->submit(true));
    }
    private void updateChoice(String label,String target){
        var list=new ArrayList<>(node().choices());var c=list.get(choice);
        list.set(choice,new DialogBook.Choice(label==null?c.label():label,target==null?c.next():target));choices(list);
    }
    private void submit(boolean save){
        try{
            String json=DialogBook.JSON.toJson(new DialogBook(1,note,List.copyOf(pages)));
            var validated=DialogBook.parse(json);
            if(save){
                PacketDistributor.sendToServer(new DialogChannel.Save(name,json));status="正在保存";
            }else minecraft.setScreen(new StoryScreen(validated,this));
        }catch(Exception e){status=Objects.toString(e.getMessage(),"参数无效");}
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        g.fill(0,0,width,height,0xffedead7);g.fill(0,0,sidebar,height,0xffd9d1b7);
        g.drawString(font,title,8,10,MealArt.TEXT,false);
        for(var l:labels)g.drawString(font,l.text,l.x,l.y,MealArt.TEXT,false);
        g.drawString(font,font.plainSubstrByWidth(status,width-sidebar-16),sidebar+8,height-37,0xff755536,false);
        for(var widget:renderables)widget.render(g,mx,my,partial);
    }
}
